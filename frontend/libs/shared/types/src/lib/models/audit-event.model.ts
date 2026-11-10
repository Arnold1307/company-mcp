export interface AuditEvent {
  id: string;
  actorId: string;
  action: string;
  targetType: string;
  targetId: string;
  details: Record<string, unknown>;
  occurredAt: string;
}

export interface AuditSearchFilters {
  from?: string;
  to?: string;
  actor?: string;
  targetId?: string;
}
