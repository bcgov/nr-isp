import {
  ChartColumn,
  Email,
  Receipt,
  Search,
  TableOfContents,
  Upload,
  type CarbonIconType,
} from '@carbon/icons-react'

export type NavigationItem = {
  path: string
  label: string
}

/** A page shown at the top level of the side navigation. */
export type NavigationLink = NavigationItem & { Icon: CarbonIconType }

/** Pages the side navigation shows under one heading. */
export type NavigationGroup = {
  label: string
  Icon: CarbonIconType
  items: NavigationItem[]
}

export type NavigationEntry = NavigationLink | NavigationGroup

/**
 * The side navigation. Each page is built behind the path listed here; confirm paths and labels
 * against the original ISP during parity review.
 */
export const NAVIGATION: NavigationEntry[] = [
  { path: '/isp-search', label: 'Search', Icon: Search },
  { path: '/isp-inbox', label: 'Inbox', Icon: Email },
  { path: '/sales-summary', label: 'Sales summary', Icon: Receipt },
  {
    label: 'Table maintenance',
    Icon: TableOfContents,
    items: [
      { path: '/mills', label: 'Mill names' },
      { path: '/unit-of-measure', label: 'Unit of measure' },
      { path: '/volume-conversion', label: 'Volume conversion' },
      { path: '/isp-lumber-species', label: 'ISP species' },
      { path: '/lumber-grades', label: 'Lumber grade' },
      { path: '/chip-destinations', label: 'Chip destination' },
      { path: '/cls-lumber-range-check', label: 'Lumber - CLS' },
      { path: '/non-cls-lumber-range-check', label: 'Lumber - Non CLS' },
      { path: '/chip-range-check', label: 'Chip range check' },
    ],
  },
  {
    label: 'Reports',
    Icon: ChartColumn,
    items: [
      { path: '/r10-report', label: 'R10 - Mill table audit' },
      { path: '/r11-report', label: 'R11 - Lumber/chip summary' },
      { path: '/r12-report', label: 'R12 - Sales summary audit' },
      { path: '/r13-report', label: 'R13 - Ad hoc' },
    ],
  },
]

const pagesOf = (navigation: NavigationEntry[]): NavigationItem[] =>
  navigation.flatMap((entry) => ('items' in entry ? entry.items : entry))

export const NAVIGATION_ITEMS = pagesOf(NAVIGATION)

export const UPLOAD_MILL_REPORTS_PATH = '/upload-mill-reports'

/** The side navigation for a submitter, who sees none of the staff pages. */
export const SUBMITTER_NAVIGATION: NavigationEntry[] = [
  { path: UPLOAD_MILL_REPORTS_PATH, label: 'Upload mill reports', Icon: Upload },
]

export const SUBMITTER_NAVIGATION_ITEMS = pagesOf(SUBMITTER_NAVIGATION)

/** Whether a pathname is a page's own path or below it. */
export const isPathWithin = (pathname: string, pagePath: string): boolean =>
  pathname === pagePath || pathname.startsWith(`${pagePath}/`)

/** Whether a path names an ISP page, whichever kind of user it is for. */
export const isKnownAppPath = (pathname: string): boolean =>
  [...NAVIGATION_ITEMS, ...SUBMITTER_NAVIGATION_ITEMS].some((item) =>
    isPathWithin(pathname, item.path),
  )
