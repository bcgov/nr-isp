/**
 * The parts of POST /api/mill-report-submissions/preview the upload page shows. Nothing is saved
 * when a preview is made.
 */
export type MillReportPreview = {
  /** False when the file is not a readable mill report; only fileErrors then says anything. */
  fileRead: boolean
  /** The file was read and no blocking error was found. Review flags never block. */
  acceptable: boolean
  fileErrors: MillReportFileError[]
  reportYear: number | null
  reportMonth: number | null
  /** Null unless the account may report for that mill number and month. */
  mill: ReportingMill | null
  /** The filed report a save would replace, or null when it would replace none. */
  reportToBeReplaced: FiledMillReport | null
  lumberLines: LumberLine[]
  chipLines: ChipLine[]
  /** Null when the line rules did not run. */
  totals: MillReportTotals | null
  blockingErrors: MillReportFinding[]
  /** Lines that can be accepted but that ministry staff review before approval. */
  reviewFlags: MillReportFinding[]
}

/** Why a file could not be read. The line and column are null when the problem has no position. */
export type MillReportFileError = {
  code: string
  xmlLineNumber: number | null
  xmlColumnNumber: number | null
  message: string
}

export type ReportingMill = {
  millNumber: number
  millName: string
  clientNumber: string
  clientLocnCode: string
}

export type FiledMillReport = {
  millReportId: number
  /** It came in as a file rather than being keyed in by staff. */
  receivedElectronically: boolean
}

export type DetailType = 'LUMBER' | 'CHIP'

export type MillReportFinding = {
  code: string
  message: string
  xmlLineNumber: number | null
  /**
   * The line the finding is about, or null when it is about the whole report. This identifies the
   * line, not xmlLineNumber: a file written on a single line puts every detail on line 1.
   */
  submittedDetail: { detailType: DetailType; positionInFile: number } | null
}

export type LumberLine = {
  positionInFile: number
  submitted: {
    xmlLineNumber: number
    species: string | null
    lumberGrade: string | null
    size: string | null
    finishType: string | null
    thickness: number | null
    width: number | null
    thicknessAndWidthUnitOfMeasure: string | null
    volumeUnitOfMeasure: string | null
    volume: number | null
    amount: number | null
    invoiceNumber: string | null
  }
  /** Null when the lumber rules did not run. */
  derived: {
    lumberGroup: 'CLS' | 'NON_CLS' | null
    convertedVolume: number | null
    averageUnitPrice: number | null
  } | null
}

export type ChipLine = {
  positionInFile: number
  submitted: {
    xmlLineNumber: number
    species: string | null
    rollupSpecies: string | null
    unitOfMeasure: string | null
    wholeLogIndicator: string | null
    destinationCode: string | null
    destinationDescription: string | null
    volume: number | null
    amount: number | null
    invoiceNumber: string | null
  }
  /** Null when the chip rules did not run. */
  derived: {
    chipRollupCode: string | null
    convertedVolume: number | null
    averageUnitPrice: number | null
  } | null
}

/** Each group is null when its rules did not run. */
export type MillReportTotals = {
  clsLumber: GroupTotals | null
  nonClsLumber: GroupTotals | null
  chips: GroupTotals | null
}

export type GroupTotals = {
  lineCount: number
  totalSales: number
  totalConvertedVolume: number
}
