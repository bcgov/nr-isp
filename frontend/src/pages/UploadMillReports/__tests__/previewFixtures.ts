import type { ChipLine, LumberLine, MillReportPreview } from '@/interfaces/MillReportPreview'

/** Synthetic answers of the preview API, shared by the unit and browser tests. */

const clsLine: LumberLine = {
  positionInFile: 1,
  submitted: {
    xmlLineNumber: 12,
    species: 'SP',
    lumberGrade: '2B',
    size: '2x4',
    finishType: null,
    thickness: null,
    width: null,
    thicknessAndWidthUnitOfMeasure: 'IN',
    volumeUnitOfMeasure: 'MBM',
    volume: 80,
    amount: 56000,
    invoiceNumber: 'INV-1',
  },
  derived: { lumberGroup: 'CLS', convertedVolume: 80, averageUnitPrice: 700 },
}

const nonClsLine: LumberLine = {
  positionInFile: 2,
  submitted: {
    ...clsLine.submitted,
    xmlLineNumber: 23,
    species: 'FI',
    lumberGrade: null,
    size: null,
    finishType: 'D',
    thickness: 38,
    width: 89,
    thicknessAndWidthUnitOfMeasure: 'MM',
    volume: 10,
    amount: 6000,
    invoiceNumber: null,
  },
  derived: { lumberGroup: 'NON_CLS', convertedVolume: 8.95, averageUnitPrice: 670.39 },
}

const chipLine: ChipLine = {
  positionInFile: 1,
  submitted: {
    xmlLineNumber: 34,
    species: 'SP',
    rollupSpecies: null,
    unitOfMeasure: 'BDT',
    wholeLogIndicator: 'N',
    destinationCode: 'PGPP',
    destinationDescription: null,
    volume: 300,
    amount: 30000,
    invoiceNumber: null,
  },
  derived: { chipRollupCode: 'SPF', convertedVolume: 275.577, averageUnitPrice: 108.86 },
}

export const acceptablePreview: MillReportPreview = {
  fileRead: true,
  acceptable: true,
  fileErrors: [],
  reportYear: 2026,
  reportMonth: 10,
  mill: {
    millNumber: 4200,
    millName: 'Synthetic Spruce Mill',
    clientNumber: '00012345',
    clientLocnCode: '01',
  },
  reportToBeReplaced: null,
  lumberLines: [clsLine, nonClsLine],
  chipLines: [chipLine],
  totals: {
    clsLumber: { lineCount: 1, totalSales: 56000, totalConvertedVolume: 80 },
    nonClsLumber: { lineCount: 1, totalSales: 6000, totalConvertedVolume: 8.95 },
    chips: { lineCount: 1, totalSales: 30000, totalConvertedVolume: 275.577 },
  },
  blockingErrors: [],
  reviewFlags: [],
}

/** Accepted, but staff look at two lines, and a save would replace an earlier report. */
export const flaggedPreview: MillReportPreview = {
  ...acceptablePreview,
  reportToBeReplaced: { millReportId: 5001, receivedElectronically: true },
  reviewFlags: [
    {
      code: 'NEG_VOL',
      message: 'Volume is less than 0. Please verify.',
      xmlLineNumber: 12,
      submittedDetail: { detailType: 'LUMBER', positionInFile: 1 },
    },
    {
      code: 'CH_RNG_H',
      message: 'The average unit price is above the expected range for this rollup species.',
      xmlLineNumber: 34,
      submittedDetail: { detailType: 'CHIP', positionInFile: 1 },
    },
  ],
}

/** One error about the whole report, one about a line, and a flag on another line. */
export const blockedPreview: MillReportPreview = {
  ...acceptablePreview,
  acceptable: false,
  blockingErrors: [
    {
      code: 'CONTACT_PHONE_INVALID',
      message: 'Contact phone must be a 10-digit telephone number starting with the area code.',
      xmlLineNumber: 45,
      submittedDetail: null,
    },
    {
      code: 'LUMBER_SPECIES_INVALID',
      message: 'Species FI is not an ISP species for lumber.',
      xmlLineNumber: 23,
      submittedDetail: { detailType: 'LUMBER', positionInFile: 2 },
    },
  ],
  reviewFlags: [flaggedPreview.reviewFlags[1]],
}

/** A mill the account may not report for: no mill is named and no line rule ran. */
export const unavailableMillPreview: MillReportPreview = {
  ...acceptablePreview,
  acceptable: false,
  mill: null,
  lumberLines: [{ ...clsLine, derived: null }],
  chipLines: [],
  totals: null,
  blockingErrors: [
    {
      code: 'MILL_NOT_AVAILABLE',
      message: 'Mill number 4300 is not available for your account.',
      xmlLineNumber: 44,
      submittedDetail: null,
    },
  ],
}

export const unreadablePreview: MillReportPreview = {
  fileRead: false,
  acceptable: false,
  fileErrors: [
    {
      code: 'NOT_WELL_FORMED',
      xmlLineNumber: 14,
      xmlColumnNumber: 7,
      message: 'The element type "isp:volume" must be closed.',
    },
  ],
  reportYear: null,
  reportMonth: null,
  mill: null,
  reportToBeReplaced: null,
  lumberLines: [],
  chipLines: [],
  totals: null,
  blockingErrors: [],
  reviewFlags: [],
}
