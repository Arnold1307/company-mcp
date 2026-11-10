/** Produces the shared MCP client configuration snippet for a project. */
export function createProjectSnippet(projectSlug: string): string {
  return JSON.stringify({
    mcpServers: {
      [`tpr-${projectSlug}`]: {
        command: 'npx',
        args: ['-y', '@tpr/client', '--project', projectSlug],
        env: {
          TPR_SERVER_URL: 'http://localhost:8080',
          TPR_API_KEY: 'ccr_live_YOUR_TOKEN_HERE',
        },
      },
    },
  }, null, 2);
}
