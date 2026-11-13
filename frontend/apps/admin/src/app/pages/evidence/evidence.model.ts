/**
 * Release evidence (`sdlc-evidence/v1`, WS-06). Mirrors the fields of
 * `sdlc-contracts/schemas/sdlc-evidence-v1.schema.json` that the admin page reads.
 *
 * {@link EvidenceReleaseSummary} is the item of the list endpoint
 * `GET /api/v1/evidence/releases`. Its exact shape is not yet fixed by the backend;
 * the field names here are the agreed working assumption.
 */

/** `complete` = every station is documented; `with_gaps` = at least one gap. */
export type EvidenceStatus = 'complete' | 'with_gaps';

export type EvidenceGapCode =
  | 'MERGE_WITHOUT_REVIEW_REPORT'
  | 'MERGE_WITHOUT_HUMAN_APPROVAL'
  | 'CRITERION_WITHOUT_EVIDENCE'
  | 'SPEC_WITHOUT_APPROVAL';

/** A missing station, named explicitly ("nichts verschweigen"). */
export interface EvidenceGap {
  code: EvidenceGapCode;
  subject: string;
  reason: string;
}

/** One entry of `GET /api/v1/evidence/releases`. */
export interface EvidenceReleaseSummary {
  releaseId: string;
  projectSlug: string;
  status: EvidenceStatus;
  builtAt: string;
}

/** The JSON document `GET /api/v1/evidence/releases/{releaseId}`. */
export interface EvidenceDocument {
  schema_version: 'sdlc-evidence/v1';
  status: EvidenceStatus;
  release: {
    id: string;
    built_at: string;
    built_by: string;
    environment: string;
    revision: number;
  };
  gaps: EvidenceGap[];
  integrity: {
    hash_algorithm: string;
    hash: string;
    previous_hash: string | null;
  };
}

/** Download targets of one release (relative to the backend origin or absolute). */
export interface EvidenceDownloadLinks {
  json: string;
  html: string;
  pdf: string;
}
