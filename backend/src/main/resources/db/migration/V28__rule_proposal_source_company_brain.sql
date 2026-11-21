-- Das eigenstaendige Code-Wiki ist in company-brain aufgegangen (ADR-003).
-- Regelvorschlaege aus dem alten Wiki fuehren kuenftig company-brain als Quellsystem.
-- V25 bleibt unveraendert (Flyway-Pruefsumme); der alte Wert muss hier als Datenwert stehen.
UPDATE rule_proposal
SET source_system = 'company-brain'
WHERE source_system = 'openwiki';
