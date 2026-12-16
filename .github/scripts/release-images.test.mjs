import assert from 'node:assert/strict'
import { execFileSync, spawnSync } from 'node:child_process'
import { existsSync, mkdtempSync, mkdirSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { test } from 'node:test'
import { validateManifest } from './release-images.mjs'

const script = fileURLToPath(new URL('./release-images.mjs', import.meta.url))
const workflows = fileURLToPath(new URL('../workflows/', import.meta.url))
const expected = { repository: 'bcgov/nr-isp', sha: 'a'.repeat(40), run_id: '123', run_attempt: '2' }
const images = {
  backend_image: `ghcr.io/bcgov/nr-isp/backend@sha256:${'b'.repeat(64)}`,
  frontend_image: `ghcr.io/bcgov/nr-isp/frontend@sha256:${'c'.repeat(64)}`,
}
const recorded = { BACKEND_IMAGE: images.backend_image, FRONTEND_IMAGE: images.frontend_image }

test('accepts exactly the immutable image pair recorded for the successful TEST attempt', () => {
  assert.deepEqual(validateManifest({ ...expected, ...images }, expected), images)
})

for (const key of Object.keys(expected)) {
  test(`rejects a release manifest from another ${key}`, () => {
    assert.throws(() => validateManifest({ ...expected, ...images, [key]: 'different' }, expected))
  })
}

for (const value of [
  'ghcr.io/bcgov/nr-isp/backend:123',
  `ghcr.io/other/repository/backend@sha256:${'b'.repeat(64)}`,
  images.frontend_image,
  `${images.backend_image}\nextra=output`,
  'ghcr.io/bcgov/nr-isp/backend@sha256:missing',
]) {
  test(`rejects invalid backend reference ${JSON.stringify(value)}`, () => {
    assert.throws(() => validateManifest({ ...expected, ...images, backend_image: value }, expected))
  })
}

function fixture(t) {
  const dir = mkdtempSync(join(tmpdir(), 'isp-release-test-'))
  t.after(() => rmSync(dir, { recursive: true, force: true }))
  mkdirSync(join(dir, 'bin'))
  const env = {
    ...process.env,
    GIT_CONFIG_GLOBAL: '/dev/null',
    GIT_CONFIG_NOSYSTEM: '1',
    GITHUB_REPOSITORY: expected.repository,
    GITHUB_REF: 'refs/heads/main',
    GITHUB_OUTPUT: join(dir, 'outputs'),
    GITHUB_STEP_SUMMARY: join(dir, 'summary'),
    GITHUB_RUN_ID: expected.run_id,
    GITHUB_RUN_ATTEMPT: expected.run_attempt,
    CAPTURE_ATTEMPT: expected.run_attempt,
    PATH: `${join(dir, 'bin')}:${process.env.PATH}`,
    RELEASE_TAG: 'v1.0.0',
    PR_NUMBER: '123',
  }
  const git = (...args) => execFileSync('git', args, { cwd: dir, env, encoding: 'utf8' }).trim()
  const commit = (...args) => git('-c', 'user.name=Test', '-c', 'user.email=test@example.invalid',
    '-c', 'commit.gpgsign=false', '-c', 'tag.gpgsign=false', ...args)
  git('init', '-q', '--initial-branch=main')
  commit('commit', '-q', '--allow-empty', '-m', 'test')
  git('tag', 'v1.0.0')
  env.GITHUB_SHA = git('rev-parse', 'HEAD')
  // A merge of an up-to-date PR: the PR head is another commit with the merged tree.
  git('remote', 'add', 'origin', `file://${dir}`)
  const head = commit('commit-tree', 'HEAD^{tree}', '-m', 'PR head')
  git('update-ref', 'refs/pull/123/head', head)
  // The registry holds only the tags a build of the PR head pushes.
  const registry = (tag = head) => JSON.stringify({
    [`ghcr.io/bcgov/nr-isp/backend:${tag}`]: images.backend_image.split('@')[1],
    [`ghcr.io/bcgov/nr-isp/frontend:${tag}`]: images.frontend_image.split('@')[1],
  })
  env.MOCK_REGISTRY = registry()
  const workflowRun = {
    id: 123, run_attempt: 2, head_sha: env.GITHUB_SHA,
    head_branch: 'main', event: 'push', conclusion: 'success',
  }
  env.MOCK_GH_RESPONSE = JSON.stringify({ workflow_runs: [workflowRun] })
  writeFileSync(join(dir, 'bin', 'gh'), `#!${process.execPath}\nprocess.stdout.write(process.env.MOCK_GH_RESPONSE)\n`, { mode: 0o755 })
  writeFileSync(join(dir, 'bin', 'docker'), `#!${process.execPath}
const ref = process.argv.find(a => a.startsWith('ghcr.io/'))
const digest = JSON.parse(process.env.MOCK_REGISTRY)[ref]
if (!digest) { console.error('ERROR: ' + ref + ': not found'); process.exit(1) }
process.stdout.write(JSON.stringify({ digest }))
`, { mode: 0o755 })
  const execute = (command, overrides = {}, file) => spawnSync(process.execPath,
    [script, command, ...(file ? [file] : [])], { cwd: dir, env: { ...env, ...overrides }, encoding: 'utf8' })
  return { dir, env, git, commit, head, registry, workflowRun, execute }
}

test('resolves a tested main commit from lightweight and annotated tags', t => {
  const f = fixture(t)
  assert.equal(f.execute('resolve').status, 0)
  assert.match(readFileSync(f.env.GITHUB_OUTPUT, 'utf8'), new RegExp(`sha=${f.env.GITHUB_SHA}\\nrun_id=123\\nrun_attempt=2`))
  f.commit('tag', '-a', 'v1.0.1', '-m', 'annotated')
  assert.equal(f.execute('resolve', { RELEASE_TAG: 'v1.0.1' }).status, 0)
})

test('rejects dispatches outside main, missing or malformed tags, and unmerged commits', t => {
  const f = fixture(t)
  for (const overrides of [
    { GITHUB_REF: 'refs/heads/feature' },
    { RELEASE_TAG: 'missing' },
    { RELEASE_TAG: 'main' },
    { RELEASE_TAG: 'v1;echo injected' },
    { RELEASE_TAG: '../main' },
  ]) assert.notEqual(f.execute('resolve', overrides).status, 0)
  f.commit('commit', '-q', '--allow-empty', '-m', 'not in selected main')
  f.git('tag', 'unmerged')
  assert.notEqual(f.execute('resolve', { RELEASE_TAG: 'unmerged' }).status, 0)
})

test('rejects absent, failed, wrong-commit and wrong-event TEST runs', t => {
  const f = fixture(t)
  for (const runs of [[],
    [{ ...f.workflowRun, conclusion: 'failure' }],
    [{ ...f.workflowRun, head_sha: 'f'.repeat(40) }],
    [{ ...f.workflowRun, event: 'pull_request' }],
    [{ ...f.workflowRun, head_branch: 'feature' }],
  ]) {
    assert.notEqual(f.execute('resolve', { MOCK_GH_RESPONSE: JSON.stringify({ workflow_runs: runs }) }).status, 0)
  }
})

test('captures, records and validates the same digests without resolving mutable tags again', t => {
  const f = fixture(t)
  assert.equal(f.execute('capture').status, 0)
  assert.match(readFileSync(f.env.GITHUB_OUTPUT, 'utf8'), new RegExp(images.backend_image))
  const file = join(f.dir, 'candidate.json')
  assert.equal(f.execute('record', recorded, file).status, 0)
  assert.equal(f.execute('validate', { RELEASE_SHA: f.env.GITHUB_SHA, TEST_RUN_ID: '123', TEST_RUN_ATTEMPT: '2' }, file).status, 0)
  assert.notEqual(f.execute('validate', { RELEASE_SHA: f.env.GITHUB_SHA, TEST_RUN_ID: '123', TEST_RUN_ATTEMPT: '3' }, file).status, 0)
  assert.notEqual(f.execute('capture', { PR_NUMBER: '' }).status, 0)
  assert.notEqual(f.execute('record', { CAPTURE_ATTEMPT: '1', ...recorded }, file).status, 0)
})

test('refuses a stale fallback image that carries only the PR number tag', t => {
  const f = fixture(t)
  // A build that skipped the head commit and retagged an older image as the PR number.
  const result = f.execute('capture', { MOCK_REGISTRY: f.registry('123') })
  assert.notEqual(result.status, 0)
  assert.match(result.stderr, /No backend image was built from PR #123 head/)
  assert.equal(existsSync(f.env.GITHUB_OUTPUT), false)
})

test('refuses images from a PR that was behind main when merged', t => {
  const f = fixture(t)
  // An earlier merge changed main after the PR's last sync, so the merged tree differs from the PR head.
  writeFileSync(join(f.dir, 'earlier-merge.txt'), 'merged after the PR branched\n')
  f.git('add', 'earlier-merge.txt')
  f.commit('commit', '-q', '-m', 'merge of a PR that was behind main')
  const result = f.execute('capture', { GITHUB_SHA: f.git('rev-parse', 'HEAD') })
  assert.notEqual(result.status, 0)
  assert.match(result.stderr, /behind main/)
  assert.equal(existsSync(f.env.GITHUB_OUTPUT), false)
})

test('refuses missing or renamed images and an unknown PR', t => {
  const f = fixture(t)
  const registry = JSON.parse(f.env.MOCK_REGISTRY)
  const backend = `ghcr.io/bcgov/nr-isp/backend:${f.head}`
  const frontend = `ghcr.io/bcgov/nr-isp/frontend:${f.head}`
  for (const [store, component] of [
    [{ [backend]: registry[backend] }, 'frontend'],
    [{ [`ghcr.io/bcgov/nr-isp/api:${f.head}`]: registry[backend], [frontend]: registry[frontend] }, 'backend'],
    [{}, 'backend'],
  ]) {
    const result = f.execute('capture', { MOCK_REGISTRY: JSON.stringify(store) })
    assert.notEqual(result.status, 0)
    assert.match(result.stderr, new RegExp(`No ${component} image was built`))
  }
  assert.notEqual(f.execute('capture', { PR_NUMBER: '124' }).status, 0)
  assert.equal(existsSync(f.env.GITHUB_OUTPUT), false)
})

test('refuses images tagged for an earlier push of the PR', t => {
  const f = fixture(t)
  const earlier = f.commit('commit-tree', 'HEAD^{tree}', '-m', 'earlier PR head')
  assert.notEqual(f.execute('capture', { MOCK_REGISTRY: f.registry(earlier) }).status, 0)
  assert.equal(f.execute('capture').status, 0)
  assert.match(readFileSync(f.env.GITHUB_OUTPUT, 'utf8'), new RegExp(`backend_image=${images.backend_image}\\n`))
})

test('PR previews deploy only the images tagged with the PR head commit', t => {
  const f = fixture(t)
  const preview = { DEPLOY_ENV: 'dev', PR_HEAD_SHA: f.head, IMAGE_TAG: f.head }
  assert.equal(f.execute('check-deploy', preview).status, 0)
  for (const overrides of [
    { IMAGE_TAG: '123' },
    { IMAGE_TAG: 'f'.repeat(40) },
    { IMAGE_TAG: '', PR_HEAD_SHA: '' },
    { BACKEND_IMAGE: images.backend_image },
  ]) {
    const result = f.execute('check-deploy', { ...preview, ...overrides })
    assert.notEqual(result.status, 0, JSON.stringify(overrides))
    assert.match(result.stderr, /PR head commit SHA/)
  }
})

test('refuses to put older code back on a preview when an old run is re-run', t => {
  const f = fixture(t)
  const preview = { DEPLOY_ENV: 'dev', PR_HEAD_SHA: f.head, IMAGE_TAG: f.head }
  f.git('update-ref', 'refs/pull/123/head', f.commit('commit-tree', 'HEAD^{tree}', '-m', 'newer PR head'))
  const result = f.execute('check-deploy', preview)
  assert.notEqual(result.status, 0)
  assert.match(result.stderr, /PR #123 has a newer commit/)
  assert.notEqual(f.execute('check-deploy', { ...preview, PR_NUMBER: '' }).status, 0)
})

test('TEST and PROD deploy only digest-pinned images of this repository', t => {
  const f = fixture(t)
  for (const environment of ['test', 'prod']) {
    assert.equal(f.execute('check-deploy', { DEPLOY_ENV: environment, ...recorded }).status, 0)
    for (const overrides of [
      { BACKEND_IMAGE: 'ghcr.io/bcgov/nr-isp/backend:123' },
      { BACKEND_IMAGE: images.frontend_image },
      { FRONTEND_IMAGE: `ghcr.io/bcgov/nr-isp-renamed/frontend@sha256:${'c'.repeat(64)}` },
      { FRONTEND_IMAGE: '' },
    ]) {
      const result = f.execute('check-deploy', { DEPLOY_ENV: environment, ...recorded, ...overrides })
      assert.notEqual(result.status, 0, JSON.stringify(overrides))
      assert.match(result.stderr, /pinned by SHA-256 digest/)
    }
  }
})

test('a partial rerun records nothing until all Merge jobs run again', t => {
  const f = fixture(t)
  const file = join(f.dir, 'candidate.json')
  // Attempt 2 reran only the failed jobs, so its image outputs come from attempt 1's capture.
  const partial = f.execute('record', { CAPTURE_ATTEMPT: '1', ...recorded }, file)
  assert.notEqual(partial.status, 0)
  assert.match(partial.stderr, /Rerun all Merge jobs/)
  assert.equal(existsSync(file), false)
  assert.equal(f.execute('record', recorded, file).status, 0)
  // Release PROD resolves the latest successful attempt; a candidate from any other attempt is refused.
  const firstAttempt = { RELEASE_SHA: f.env.GITHUB_SHA, TEST_RUN_ID: '123', TEST_RUN_ATTEMPT: '1' }
  assert.notEqual(f.execute('validate', firstAttempt, file).status, 0)
})

test('records the merged tree and releases only a candidate whose tree matches the commit', t => {
  const f = fixture(t)
  const file = join(f.dir, 'candidate.json')
  assert.equal(f.execute('record', recorded, file).status, 0)
  const manifest = JSON.parse(readFileSync(file, 'utf8'))
  assert.equal(manifest.tree, f.git('rev-parse', 'HEAD^{tree}'))

  const release = { RELEASE_SHA: f.env.GITHUB_SHA, TEST_RUN_ID: '123', TEST_RUN_ATTEMPT: '2' }
  assert.equal(f.execute('validate', release, file).status, 0)

  writeFileSync(file, JSON.stringify({ ...manifest, tree: undefined }))
  const unchecked = f.execute('validate', release, file)
  assert.notEqual(unchecked.status, 0)
  assert.match(unchecked.stderr, /recorded before Merge checked its images/)

  writeFileSync(file, JSON.stringify({ ...manifest, tree: 'f'.repeat(40) }))
  assert.notEqual(f.execute('validate', release, file).status, 0)
})

test('rolls PROD back to the retained pair tested for an earlier tag', t => {
  const f = fixture(t)
  const older = { sha: f.env.GITHUB_SHA, file: join(f.dir, 'older.json') }
  assert.equal(f.execute('record', recorded, older.file).status, 0)

  writeFileSync(join(f.dir, 'change.txt'), 'later release\n')
  f.git('add', 'change.txt')
  f.commit('commit', '-q', '-m', 'later release')
  const newer = { sha: f.git('rev-parse', 'HEAD'), file: join(f.dir, 'newer.json') }
  const newerImages = {
    BACKEND_IMAGE: `ghcr.io/bcgov/nr-isp/backend@sha256:${'d'.repeat(64)}`,
    FRONTEND_IMAGE: `ghcr.io/bcgov/nr-isp/frontend@sha256:${'e'.repeat(64)}`,
  }
  const newerRun = { GITHUB_SHA: newer.sha, GITHUB_RUN_ID: '456', GITHUB_RUN_ATTEMPT: '1', CAPTURE_ATTEMPT: '1' }
  assert.equal(f.execute('record', { ...newerRun, ...newerImages }, newer.file).status, 0)

  const rollback = {
    RELEASE_SHA: older.sha, TEST_RUN_ID: '123', TEST_RUN_ATTEMPT: '2', GITHUB_OUTPUT: join(f.dir, 'rollback'),
  }
  assert.equal(f.execute('validate', rollback, older.file).status, 0)
  assert.equal(readFileSync(rollback.GITHUB_OUTPUT, 'utf8'),
    `backend_image=${images.backend_image}\nfrontend_image=${images.frontend_image}\n`)
  // Neither release can borrow the other's images.
  assert.notEqual(f.execute('validate', rollback, newer.file).status, 0)
  assert.notEqual(f.execute('validate', { ...rollback, RELEASE_SHA: newer.sha }, older.file).status, 0)
})

test('PR workflows build every image from the head and redeploy previews for script changes', () => {
  for (const file of readdirSync(workflows)) {
    assert.doesNotMatch(readFileSync(join(workflows, file), 'utf8'), /tag_fallback/, file)
  }
  const prOpen = readFileSync(join(workflows, 'pr-open.yml'), 'utf8')
  assert.match(prOpen, /tags: \$\{\{ github\.event\.pull_request\.head\.sha \}\}/)
  const triggers = prOpen.match(/^\s+triggers: (.+)$/m)[1]
  for (const path of ['backend/', 'frontend/', '.github/workflows/', '.github/scripts/']) {
    assert.ok(triggers.includes(`'${path}'`), `PR deploy triggers miss ${path}`)
  }
})
