/**
 * Governance contracts: model registry (`/api/v1/models/registry`) and run ledger
 * (`/api/v1/analytics/laeufe`, `/api/v1/analytics/kosten`). Both are ADMIN only.
 *
 * Mirrors `de.papplic.ccr.models.ApprovedModel`, `de.papplic.ccr.portal.dto.ModelApprovalRequest`
 * and `de.papplic.ccr.analytics.{RunLedgerEntry, RunCost}`.
 */

export const DATA_CLASSIFICATIONS = [
  'PUBLIC',
  'INTERNAL',
  'CONFIDENTIAL',
  'RESTRICTED',
] as const;

export type DataClassification = (typeof DATA_CLASSIFICATIONS)[number];

/** One entry of the tenant's model registry. A missing entry means "not approved". */
export interface ModelApproval {
  modelId: string;
  displayName: string;
  provider: string;
  maxClassification: DataClassification;
  hostingType: string;
  description: string;
  active: boolean;
}

/** Body of `PUT /api/v1/models/registry` (same fields as {@link ModelApproval}). */
export type ModelApprovalRequest = ModelApproval;

/** One reported run. Optional lineage fields may be null for older reports. */
export interface RunLedgerEntry {
  laufRef: string;
  skillHash: string | null;
  modelId: string | null;
  dataClassification: DataClassification | null;
  costEur: number;
  createdAt: string;
}

/** Cost sum per `laufRef` over the selected period. */
export interface RunCost {
  laufRef: string;
  costEur: number;
  eventCount: number;
}
