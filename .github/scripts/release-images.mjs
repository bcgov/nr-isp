import { execFileSync } from 'node:child_process'
import { appendFileSync, readFileSync, writeFileSync } from 'node:fs'
import { pathToFileURL } from 'node:url'

const run = (command, args) => execFileSync(command, args, { encoding: 'utf8' }).trim()
const output = (values) => {
  for (const [key, value] of Object.entries(values)) {
    appendFileSync(process.env.GITHUB_OUTPUT, `${key}=${value}\n`)
  }
}

// A digest names exactly one image, so TEST and PROD run the bytes that were tested, whatever
// happens to the tags afterwards.
function validateImages(repository, images) {
  for (const component of ['backend', 'frontend']) {
    const image = images[`${component}_image`]
    const prefix = `ghcr.io/${repository.toLowerCase()}/${component}@`
    if (typeof image !== 'string' || !image.startsWith(prefix) ||
        !/^sha256:[a-f0-9]{64}$/.test(image.slice(prefix.length))) {
      throw new Error(`TEST and PROD require the repository's ${component} image pinned by SHA-256 digest`)
    }
  }
  return { backend_image: images.backend_image, frontend_image: images.frontend_image }
}

export function validateManifest(manifest, expected) {
  for (const key of ['repository', 'sha', 'run_id', 'run_attempt']) {
    if (!expected[key] || manifest[key] !== expected[key]) {
      throw new Error(`Release manifest ${key} does not match the successful TEST run`)
    }
  }
  return validateImages(expected.repository, manifest)
}

function main() {
  const env = process.env
  const identity = {
    repository: env.GITHUB_REPOSITORY,
    sha: env.GITHUB_SHA,
    run_id: env.GITHUB_RUN_ID,
    run_attempt: env.GITHUB_RUN_ATTEMPT,
  }
  switch (process.argv[2]) {
    case 'check-deploy': {
      if (env.DEPLOY_ENV === 'dev') {
        // The PR number tag moves with every push, so an older run would deploy a newer build.
        if (!/^[a-f0-9]{40}$/.test(env.PR_HEAD_SHA ?? '') || env.IMAGE_TAG !== env.PR_HEAD_SHA ||
            env.BACKEND_IMAGE || env.FRONTEND_IMAGE) {
          throw new Error('PR previews deploy the images tagged with the PR head commit SHA')
        }
        // A re-run keeps its original head SHA, so an old run would put older code back on the preview.
        const [currentHead] = run('git', ['ls-remote', 'origin', `refs/pull/${env.PR_NUMBER}/head`]).split('\t')
        if (currentHead !== env.PR_HEAD_SHA) {
          throw new Error(`PR #${env.PR_NUMBER} has a newer commit. Nothing was deployed. Re-run the latest commit's checks.`)
        }
        break
      }
      validateImages(env.GITHUB_REPOSITORY, { backend_image: env.BACKEND_IMAGE, frontend_image: env.FRONTEND_IMAGE })
      break
    }
    case 'capture': {
      if (!/^[1-9][0-9]*$/.test(env.PR_NUMBER ?? '')) throw new Error('Missing merged PR number')
      // The PR's images were built from its head commit. They hold this commit's code only if the head
      // has this commit's tree, which merging gives only when the PR was up to date with main.
      run('git', ['fetch', '--quiet', '--no-tags', '--depth=1', 'origin', `refs/pull/${env.PR_NUMBER}/head`])
      const head = run('git', ['rev-parse', 'FETCH_HEAD^{commit}'])
      if (run('git', ['rev-parse', 'FETCH_HEAD^{tree}']) !== run('git', ['rev-parse', `${env.GITHUB_SHA}^{tree}`])) {
        throw new Error(`PR #${env.PR_NUMBER} was behind main when merged, so its images miss earlier merges. ` +
          'Nothing was deployed. Sync the next PR with main, wait for its checks and merge it to deploy main.')
      }
      const images = {}
      for (const component of ['backend', 'frontend']) {
        const repository = `ghcr.io/${env.GITHUB_REPOSITORY.toLowerCase()}/${component}`
        // Only a build of the head commit pushes its SHA tag, so no other build can stand in for it.
        let manifest
        try {
          manifest = run('docker', ['buildx', 'imagetools', 'inspect', `${repository}:${head}`,
            '--format', '{{json .Manifest}}'])
        } catch {
          throw new Error(`No ${component} image was built from PR #${env.PR_NUMBER} head ${head}. ` +
            'Nothing was deployed. Merging cancels a build that is still running. ' +
            'Sync the next PR with main, wait for its checks and merge it to deploy main.')
        }
        images[`${component}_image`] = `${repository}@${JSON.parse(manifest).digest}`
      }
      output({ ...validateManifest({ ...identity, ...images }, identity), capture_attempt: env.GITHUB_RUN_ATTEMPT })
      break
    }
    case 'record': {
      // Partial reruns can test a newer deployment while reusing this run's old image outputs.
      if (env.CAPTURE_ATTEMPT !== env.GITHUB_RUN_ATTEMPT) {
        throw new Error('Rerun all Merge jobs so this attempt redeploys and tests its own images')
      }
      const manifest = { ...identity, backend_image: env.BACKEND_IMAGE, frontend_image: env.FRONTEND_IMAGE }
      validateManifest(manifest, identity)
      // capture passed in this attempt, so the images were built from this tree; validate requires it.
      manifest.tree = run('git', ['rev-parse', `${env.GITHUB_SHA}^{tree}`])
      writeFileSync(process.argv[3], `${JSON.stringify(manifest, null, 2)}\n`)
      break
    }
    case 'resolve': {
      if (env.GITHUB_REF !== 'refs/heads/main') throw new Error('Run Release PROD from the main branch')
      const tag = env.RELEASE_TAG ?? ''
      // Restrict the input before it reaches git or any workflow output.
      if (!/^[A-Za-z0-9][A-Za-z0-9._/-]*$/.test(tag)) throw new Error('Invalid release tag')
      run('git', ['check-ref-format', `refs/tags/${tag}`])
      const sha = run('git', ['rev-parse', '--verify', `refs/tags/${tag}^{commit}`])
      run('git', ['merge-base', '--is-ancestor', sha, env.GITHUB_SHA])
      const response = JSON.parse(run('gh', ['api',
        `repos/${env.GITHUB_REPOSITORY}/actions/workflows/merge.yml/runs?event=push&branch=main&head_sha=${sha}&status=success&per_page=1`]))
      const testRun = response.workflow_runs?.[0]
      if (!testRun || testRun.head_sha !== sha || testRun.head_branch !== 'main' ||
          testRun.event !== 'push' || testRun.conclusion !== 'success' ||
          !Number.isSafeInteger(testRun.id) || !Number.isSafeInteger(testRun.run_attempt)) {
        throw new Error('The tagged commit has no successful Merge workflow with TEST acceptance')
      }
      output({ sha, run_id: testRun.id, run_attempt: testRun.run_attempt })
      break
    }
    case 'validate': {
      const manifest = JSON.parse(readFileSync(process.argv[3], 'utf8'))
      const images = validateManifest(manifest, {
        repository: env.GITHUB_REPOSITORY,
        sha: env.RELEASE_SHA,
        run_id: env.TEST_RUN_ID,
        run_attempt: env.TEST_RUN_ATTEMPT,
      })
      // Without a tree, the Merge run did not check its images against the commit, so they may be older.
      if (!manifest.tree) {
        throw new Error('This release candidate was recorded before Merge checked its images against the commit, ' +
          'so they may be older than it. Release a later commit whose Merge run passed.')
      }
      // record writes this commit's tree, so any other value means record did not write this file.
      if (manifest.tree !== run('git', ['rev-parse', `${env.RELEASE_SHA}^{tree}`])) {
        throw new Error('Release manifest tree does not match the release commit')
      }
      output(images)
      appendFileSync(env.GITHUB_STEP_SUMMARY,
        `Release commit: ${manifest.sha}\n\nTEST run: https://github.com/${manifest.repository}/actions/runs/${manifest.run_id}\n\n` +
        `Backend: \`${images.backend_image}\`\n\nFrontend: \`${images.frontend_image}\`\n`)
      break
    }
    default:
      throw new Error('Expected check-deploy, capture, record, resolve, or validate')
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  try {
    main()
  } catch (error) {
    console.error(error.message)
    process.exitCode = 1
  }
}
