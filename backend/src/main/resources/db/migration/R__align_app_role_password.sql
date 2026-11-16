-- ============================================================
-- Repeatable: set the password of the application role `tpr_app` from configuration.
--
-- V5 creates `tpr_app` with a fixed password. This repeatable migration sets the password from
-- the Flyway placeholder `tpr_app_password` (application.yml: TPR_APP_PASSWORD, default
-- `tpr_app`). Flyway re-runs it whenever the resolved content changes, i.e. when the configured
-- password changes. The value must not contain a single quote.
-- ============================================================
ALTER ROLE tpr_app PASSWORD '${tpr_app_password}';
