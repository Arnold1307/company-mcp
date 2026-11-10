# Task 2.1: Draft-Version bearbeiten und verwerfen

## Ziel

Drafts können bis zur Veröffentlichung korrigiert oder verworfen werden. Lifecycle-Regeln bleiben serverseitig verbindlich.

## API

- `PUT /api/v1/items/{itemId}/versions/{versionId}` nimmt `contentType` und `content` entgegen und liefert die aktualisierte Version.
- `DELETE /api/v1/items/{itemId}/versions/{versionId}` löscht eine Draft-Version und liefert `204 No Content`.
- Beide Endpoints verwenden dieselbe Item-Scope-RBAC-Prüfung wie Publish/Deprecate/Archive.
- Version-ID muss zum Item gehören; fremde Version-IDs ergeben `404`.
- Nur Lifecycle `DRAFT` ist änderbar/löschbar. Andere Lifecycle-Zustände ergeben `409 Conflict`.
- `versionNumber`, `channel` und `createdAt` bleiben unverändert.

## Umsetzung

1. Controller-Integrationstests für Edit, Delete, Nicht-Draft `409`, fehlende Scope-Rolle `403` und Cross-Item-IDOR `404` schreiben.
2. `UpdateDraftVersionRequest` mit Bean Validation für `contentType` und `content` ergänzen.
3. `VersionService.updateDraft` und `VersionService.deleteDraft` implementieren; Tenant-Ownership weiter über `requireVersionInTenant` prüfen.
4. Controller-Endpunkte ergänzen und die bestehende Fehlerabbildung für `IllegalStateException` nutzen.
5. Backend-Testklasse und vollständige Backend-Suite laufen lassen.

## Review-Fokus

- Status wird vor jeder Mutation geprüft.
- Update kann keine Versionsnummer, Channel oder Lifecycle verändern.
- Delete kann keine veröffentlichte oder deprecated Version entfernen.
- Controller prüft Scope-Berechtigung sowie Item-Zugehörigkeit vor dem Service-Aufruf.
