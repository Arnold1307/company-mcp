-- WS-03 T8: embedding alias for OpenAI-compatible /llm/v1/embeddings.

SELECT set_config('app.current_tenant_id', 'a1a1a1a1-0000-4000-8000-000000000001', true);

INSERT INTO tpr_model_alias (tenant_id, alias, data_classification, model_id, fallback_model_id, timeout_ms) VALUES
 ('a1a1a1a1-0000-4000-8000-000000000001', 'embedding', 'PUBLIC', 'gpt-4o', NULL, 30000),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'embedding', 'INTERNAL', 'gpt-4o', NULL, 30000),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'embedding', 'CONFIDENTIAL', 'azure/gpt-4o', 'ollama/llama3', 60000),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'embedding', 'RESTRICTED', 'ollama/llama3', NULL, 60000)
ON CONFLICT (tenant_id, alias, data_classification) DO NOTHING;
