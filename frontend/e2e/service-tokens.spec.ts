import { expect, Page, test } from '@playwright/test';

async function loginAs(page: Page, account: string) {
  await page.goto('/login');
  await page.getByRole('button', { name: `Login as ${account}` }).click();
  await expect(page).toHaveURL(/\/admin/);
}

test('an admin creates a service token, a service uses it until it is revoked', async ({ page, request }) => {
  await loginAs(page, 'Alice (Admin)');
  await page.getByRole('link', { name: /Service Tokens/ }).click();
  await expect(page.getByRole('heading', { name: 'Service Tokens' })).toBeVisible();

  const name = `e2e-${Date.now()}`;
  await page.getByRole('button', { name: 'Create service token' }).click();
  await page.getByLabel('Service name').fill(name);
  await page.getByLabel('Event access').selectOption('all');
  await page.getByRole('button', { name: 'Create token', exact: true }).click();
  const token = (await page.getByTestId('service-token-value').textContent())?.trim() ?? '';
  expect(token).toMatch(/^cst_/);

  const readFeed = () => request.get('/api/v1/events', { headers: { 'X-Company-Mcp-Token': token } });
  expect((await readFeed()).status()).toBe(200);

  await page.reload();
  await expect(page.getByRole('row', { name: new RegExp(name) })).toContainText('Send and read all events');
  await expect(page.getByText(token)).toHaveCount(0);

  page.once('dialog', (dialog) => dialog.accept());
  await page.getByRole('button', { name: `Revoke service token ${name}` }).click();
  await expect(page.getByRole('row', { name: new RegExp(name) })).toContainText('Revoked');
  expect((await readFeed()).status()).toBe(401);
});

test('an editor neither sees the menu entry nor gets the list', async ({ page }) => {
  await loginAs(page, 'Bob (Editor)');
  await expect(page.getByRole('link', { name: /Service Tokens/ })).toHaveCount(0);
  await page.goto('/admin/service-tokens');
  await expect(page.getByRole('alert')).toBeVisible();
});
