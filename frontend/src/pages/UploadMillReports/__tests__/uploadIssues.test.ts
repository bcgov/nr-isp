import { describe, expect, it } from 'vitest'
import {
  blockingIssues,
  formatXmlLocation,
  issuesToCsv,
  staffReviewIssues,
} from '@/pages/UploadMillReports/uploadIssues'
import { acceptablePreview, blockedPreview, unreadablePreview } from './previewFixtures'

describe('upload issues', () => {
  it('places an unreadable file problem at its line and column', () => {
    const issues = blockingIssues(unreadablePreview)

    expect(issues).toEqual([
      {
        subject: 'File',
        xmlLineNumber: 14,
        xmlColumnNumber: 7,
        message: 'The element type "isp:volume" must be closed.',
      },
    ])
    expect(formatXmlLocation(issues[0])).toBe('Line 14, column 7')
  })

  it('names the line of the report a finding is about and keeps flags apart from errors', () => {
    const errors = blockingIssues(blockedPreview)

    expect(errors.map(({ subject }) => subject)).toEqual(['Report', 'Lumber line 2'])
    expect(errors.map(formatXmlLocation)).toEqual(['Line 45', 'Line 23'])
    expect(staffReviewIssues(blockedPreview).map(({ subject }) => subject)).toEqual(['Chip line 1'])
  })

  it('shows a dash for a problem without a position', () => {
    expect(
      formatXmlLocation({
        subject: 'File',
        xmlLineNumber: null,
        xmlColumnNumber: null,
        message: '',
      }),
    ).toBe('—')
  })
})

describe('issuesToCsv', () => {
  it('lists errors, then flags, with their file, line and column', () => {
    expect(issuesToCsv('october.xml', blockedPreview).split('\r\n')).toEqual([
      '"File","Severity","Applies to","XML line","XML column","Detail"',
      '"october.xml","Error","Report","45","","Contact phone must be a 10-digit telephone number starting with the area code."',
      '"october.xml","Error","Lumber line 2","23","","Species FI is not an ISP species for lumber."',
      '"october.xml","Staff review","Chip line 1","34","","The average unit price is above the expected range for this rollup species."',
    ])
    expect(issuesToCsv('a.xml', unreadablePreview)).toContain(
      '"a.xml","Error","File","14","7","The element type ""isp:volume"" must be closed."',
    )
  })

  it.each(['=HYPERLINK("x")', '+1', '-1', '@x', ' =1', '\t1'])(
    'keeps a spreadsheet from running %j as a formula',
    (message) => {
      const csv = issuesToCsv(message, {
        ...acceptablePreview,
        fileErrors: [{ code: 'X', xmlLineNumber: null, xmlColumnNumber: null, message }],
      })

      const guarded = `"'${message.replaceAll('"', '""')}"`
      expect(csv.split('\r\n')[1]).toBe(`${guarded},"Error","File","","",${guarded}`)
    },
  )
})
