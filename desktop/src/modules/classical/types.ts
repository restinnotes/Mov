// Exact TypeScript domain types mirroring Android core/classical/catalog/ClassicalEntities.kt
// and ClassicalDisplayNormalizer.kt.

export interface Composer {
  id: string
  name: string
  period?: string | null
}

export interface Performer {
  id: string
  name: string
  roles: Set<string>
  birth?: number | null
  death?: number | null
  creditOnly?: boolean
}

export interface Work {
  id: string
  name: string
  composerId: string
  genre?: string | null
  period?: string | null
  soloRole?: string | null
  catalogue?: string | null
}

export interface PerformanceCluster {
  id: string
}

export interface PlayableSource {
  id: string
  groupId: string
  parentTitle: string
  partTitle: string
  uploader: string
  description: string
  /** Verified source-side performer credit, never a Bilibili uploader/channel display name. */
  artistCredit: string
  partIndex: number | null
  /** Catalogue mark from a contiguous numbered sequence in the same Bili submission. */
  partCatalogue: string
}

export type ContentKind = 'PERFORMANCE' | 'LECTURE' | 'NON_CLASSICAL' | 'UNKNOWN'

export type YearKind = 'COMPOSITION' | 'RECORDING' | 'REISSUE' | 'UNRESOLVED'

export interface YearEvidence {
  year: number
  kind: YearKind
}

export interface RecordingRecognition {
  kind: ContentKind
  source: PlayableSource
  composer: Composer | null
  works: Work[]
  performers: Performer[]
  performanceCluster: PerformanceCluster | null
  unknownOrchestra: boolean
  candidates: string[]
  arrangers: Performer[]
  years: YearEvidence[]
  catalogueIssues: Set<string>
  programComposers: Composer[]
}

export function recognitionComposers(r: RecordingRecognition): Composer[] {
  return r.composer ? [r.composer] : r.programComposers
}

export function recognitionDeduplicationKey(r: RecordingRecognition): string {
  return r.performanceCluster?.id ?? `source:${r.source.id}`
}

export interface AliasRef {
  id: string
  kind: string
}

export interface HistoricalRecording {
  id: string
  workId: string
  performerIds: Set<string>
  year: number | null
  orchestraId: string | null
  sourceIds: Set<string>
  referenceCodes: Set<string>
  begin: string | null
  end: string | null
}

export interface PublishedSet {
  work: Work
  count: number
}

export interface ClassicalDictionary {
  publishedSets(genre: string, catalogue: string): PublishedSet[]
  possible(key: string): boolean
  alias(key: string): AliasRef[]
  composer(id: string): Composer | null
  performer(id: string): Performer | null
  work(id: string): Work | null
  recordings(workId: string): HistoricalRecording[]
}

export interface CatalogSpan {
  start: number
  end: number
  key: string
  refs: AliasRef[]
  field: number
}

export type ClassicalDisplayLevel = 'ORIGINAL' | 'TITLE' | 'CATALOGUED' | 'CREDITED'

export interface ClassicalDisplayFields {
  headline: string
  catalogue: string | null
  performer: string | null
  recordingDate: string | null
  movementNote: string | null
  rawTitle: string
  level: ClassicalDisplayLevel
  composer: string | null
  note: string | null
}

export type ClassicalMetadataLanguage = 'en' | 'zh'

export function parseClassicalMetadataLanguage(value?: string | null): ClassicalMetadataLanguage {
  return value === 'zh' ? 'zh' : 'en'
}
