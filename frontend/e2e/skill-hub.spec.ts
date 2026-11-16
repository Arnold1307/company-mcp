import { expect, Page, test } from '@playwright/test';

async function loginAsDemo(page: Page, accountLabel: 'Alice (Admin)' | 'Bob (Editor)' | 'Carol (Viewer)') {
  await page.goto('/login');
  await page.getByRole('button', { name: `Login as ${accountLabel}` }).click();
  await expect(page).toHaveURL(/\/admin/);
}

async function logout(page: Page) {
  await page.getByRole('button', { name: 'Open user menu' }).click();
  await page.getByRole('menuitem', { name: 'Sign out' }).click();
  await expect(page).toHaveURL(/\/login/);
}

test.describe('Company-MCP Skill Hub & Governance E2E', () => {
  test('1. Demo login, Skill Catalog discovery, Detail view & Execute Demo', async ({ page }) => {
    await loginAsDemo(page, 'Alice (Admin)');

    await page.goto('/admin/skills');
    await expect(page.getByRole('heading', { name: 'Skill Catalog' })).toBeVisible();
    await expect(page.getByText('Aktive Skills')).toBeVisible();

    const searchInput = page.getByPlaceholder(/Spring Boot Virtual Threads/i);
    await searchInput.fill('spring-boot-architecture-pro');
    await page.getByRole('button', { name: 'Suchen', exact: true }).click();

    const cardLink = page.getByRole('link', { name: /Spring Boot 4 & Virtual Threads/i }).first();
    await expect(cardLink).toBeVisible();
    await cardLink.click();

    await expect(page).toHaveURL(/\/admin\/skills\/spring-boot-architecture-pro/);
    await expect(page.getByRole('button', { name: 'Execute Demo' })).toBeVisible();

    await page.getByRole('button', { name: 'Execute Demo' }).click();
    await expect(page.getByText(/Ausführungsergebnis \(success\)/i)).toBeVisible();

    await page.getByRole('button', { name: /Bewertungen & Kommentare/i }).click();
    const commentText = `E2E Review ${Date.now()}`;
    await page.getByPlaceholder('Kommentar schreiben…').fill(commentText);
    await page.getByRole('button', { name: 'Senden', exact: true }).click();
    await expect(page.getByText(commentText)).toBeVisible();
  });

  test('2. Personal Skills CRUD, AI Audit, Benchmark, Versioning & Cleanup', async ({ page }) => {
    await loginAsDemo(page, 'Alice (Admin)');
    await page.goto('/admin/my-skills');

    await expect(page.getByRole('heading', { name: 'My Personal Skills' })).toBeVisible();
    await page.getByRole('button', { name: '+ Neuer Skill' }).click();

    const skillName = `E2E Personal Reviewer ${Date.now()}`;
    await page.getByPlaceholder(/Java Security Reviewer/i).fill(skillName);
    await page.getByPlaceholder(/Wann soll der Agent/i).fill('Bei Pull Requests');
    await page
      .locator('label.sk-field', { hasText: 'Beschreibung' })
      .locator('input')
      .fill('Automatisierte E2E Pruefung fuer sauberen Code.');
    await page
      .locator('label.sk-field', { hasText: 'SKILL.md Inhalt' })
      .locator('textarea')
      .fill('---\nname: e2e-personal\ndescription: "E2E skill"\n---\n\n# Leitlinien\n- Immer Tests schreiben.\n');

    await page.getByRole('button', { name: 'Skill erstellen' }).click();
    await expect(page.getByText(new RegExp(`Personal Skill .*${skillName}.*gespeichert`))).toBeVisible();

    await page.getByRole('button', { name: 'Audit & Benchmark' }).click();
    await page.getByRole('button', { name: 'AI Audit starten' }).click();
    await expect(page.getByText(/Audit-Score:/i)).toBeVisible();

    await page.getByRole('button', { name: 'Benchmark-Suite' }).click();
    await expect(page.getByText(/Benchmark: \d+\/100/i)).toBeVisible();

    await page.getByRole('button', { name: 'Editor & Vorschau' }).click();
    await page.getByRole('button', { name: 'Neue Version speichern' }).click();
    await expect(page.getByRole('button', { name: 'Versionen (2)' })).toBeVisible();

    await page.getByRole('button', { name: 'Löschen' }).click();
    await expect(page.getByText('Personal Skill gelöscht.')).toBeVisible();
  });

  test('3. Eval Lab executes SCRIPT matrix and saves run history', async ({ page }) => {
    await loginAsDemo(page, 'Alice (Admin)');
    await page.goto('/admin/evals');

    await expect(page.getByRole('heading', { name: 'Skill Eval Lab' })).toBeVisible();
    await page.getByRole('button', { name: /Evaluation starten/i }).click();

    await expect(page.getByRole('heading', { name: 'Ergebnis-Matrix' })).toBeVisible();
    await expect(page.locator('span.sk-badge', { hasText: 'PASS' }).first()).toBeVisible();

    const firstDelete = page.getByRole('button', { name: 'Löschen' }).first();
    await expect(firstDelete).toBeVisible();
    await firstDelete.click();
  });

  test('4. Rule Proposals displays seeded OPEN proposal immediately', async ({ page }) => {
    await loginAsDemo(page, 'Alice (Admin)');
    await page.goto('/admin/proposals');

    await expect(page.getByRole('heading', { name: 'SDLC Rule Proposals' })).toBeVisible();
    await expect(page.getByText('Idempotency Keys für REST POST Endpunkte').first()).toBeVisible();
    await expect(page.getByRole('button', { name: 'In Katalog übernehmen' })).toBeVisible();
  });

  test('5. End-to-End 4-Eyes Submission -> Notification Deep-Link -> Approve -> Eval Attestation -> Publish -> MCP Install', async ({
    page,
  }) => {
    const uniqueSlug = `e2e-gov-skill-${Date.now()}`;

    // Step 1: Bob creates and submits a new Company-scope skill submission
    await loginAsDemo(page, 'Bob (Editor)');
    await page.goto('/admin/submissions');

    await page.getByRole('button', { name: '+ Neue Submission' }).click();
    await page.getByPlaceholder(/spring-security-guide/i).fill(uniqueSlug);

    const scopeSelect = page.locator('label.sk-field', { hasText: 'Ziel-Scope' }).locator('select');
    const companyOption = await scopeSelect.locator('option', { hasText: 'COMPANY' }).first().getAttribute('value');
    if (companyOption) {
      await scopeSelect.selectOption(companyOption);
    }

    const skillMdArea = page.locator('label.sk-field', { hasText: 'SKILL.md' }).locator('textarea');
    await skillMdArea.fill(
      `---\nname: ${uniqueSlug}\ndescription: "E2E Governance Pipeline Skill für deterministische Release-Tests."\nlicense: MIT\n---\n\n# ${uniqueSlug}\n\n1. Immer saubere Tests liefern.\n`,
    );

    await page.getByRole('button', { name: /Live-Validierung/i }).click();
    await expect(page.getByText(/Live Quality Check: Score 100 \(GREEN\)/i)).toBeVisible();

    await page.getByRole('button', { name: /Erstellen & einreichen/i }).click();
    await expect(page.getByText(/eingereicht \(Quality Checks gestartet\)/i)).toBeVisible();
    await expect(page.locator('td', { hasText: 'VALIDATE' })).toBeVisible();
    await expect(page.locator('span.sk-badge', { hasText: 'PASSED' }).first()).toBeVisible();

    // Verify 4-eyes prevents Bob (author) from approving his own submission
    await page.getByRole('button', { name: 'Freigabe & Release' }).click();
    await expect(page.getByText(/Vier-Augen-Prinzip: Freigabe durch andere berechtigte Rolle erforderlich/i)).toBeVisible();
    await expect(page.getByRole('button', { name: 'Approve', exact: true })).toBeDisabled();

    // Step 2: Switch to Alice (Admin/Curator), follow Notification deep-link, approve & publish
    await logout(page);
    await loginAsDemo(page, 'Alice (Admin)');

    await page.goto('/admin/notifications');
    const notifRow = page.locator('div.sk-card', { hasText: uniqueSlug }).first();
    await expect(notifRow).toBeVisible();
    await notifRow.getByRole('link', { name: 'Öffnen' }).click();

    await expect(page).toHaveURL(/\/admin\/submissions\/.+/);
    await expect(page.getByRole('heading', { name: new RegExp(uniqueSlug) })).toBeVisible();

    await page.getByRole('button', { name: 'Freigabe & Release' }).click();
    const approveBtn = page.getByRole('button', { name: 'Approve', exact: true });
    await expect(approveBtn).toBeEnabled();
    await page.getByPlaceholder('Begründung / Review-Notiz…').fill('E2E 4-Eyes Approved');
    await approveBtn.click();
    await expect(page.getByText('Entscheidung APPROVE gespeichert.')).toBeVisible();
    await expect(page.getByText('Vier-Augen-Status (APPROVED)')).toBeVisible();

    await page.getByRole('button', { name: '1. Eval-Attestation bestätigen' }).click();
    await expect(page.getByText(/Eval-Attestation gespeichert/i)).toBeVisible();

    await page.getByRole('button', { name: '2. Publish & MCP Sync' }).click();
    await expect(page.getByText(/veröffentlicht & mit MCP-Katalog synchronisiert/i)).toBeVisible();

    // Step 3: Verify published skill appears in Catalog and installs cleanly into DEMO-SHOP
    await page.goto(`/admin/skills/${uniqueSlug}`);
    // The skill name also appears as <h1> inside the rendered SKILL.md, so target the page title only.
    await expect(page.locator('h1.sk-head__title', { hasText: uniqueSlug })).toBeVisible();
    await page.getByRole('button', { name: 'Install Skill' }).click();
    await expect(page.getByText(/Installiert in Scope/i)).toBeVisible();

    // Step 4: Verify DEMO-SHOP Installations workspace lists skill, manifest & MCP config
    await page.goto('/admin/installations');
    await expect(page.getByRole('link', { name: uniqueSlug })).toBeVisible();
    await page.getByRole('button', { name: 'Manifest (YAML)' }).click();
    await expect(page.locator('pre.sk-code-block', { hasText: uniqueSlug }).first()).toBeVisible();
    await page.getByRole('button', { name: 'MCP Config' }).click();
    await expect(page.getByText(/MCP Endpoint:/i)).toBeVisible();
  });

  test('6. AI Governance Admin verifies AI Routing, Audit Hash-Chain & Org Index', async ({ page }) => {
    await loginAsDemo(page, 'Alice (Admin)');
    await page.goto('/admin/ai-governance');

    await expect(page.getByRole('heading', { name: /AI Routes, Governance Audit & Organisation/i })).toBeVisible();
    await page.getByRole('button', { name: 'Test', exact: true }).first().click();
    await expect(page.getByText(/:\s*OK \(/i)).toBeVisible();

    await page.getByRole('button', { name: 'Governance Audit Chain' }).click();
    await expect(page.getByText(/Hash-Chain verifiziert/i)).toBeVisible();
    await page.getByRole('button', { name: 'Hash-Chain prüfen' }).click();
    await expect(page.getByText(/Hash-Chain intakt/i)).toBeVisible();

    await page.getByRole('button', { name: 'Teams, Kategorien & Index' }).click();
    await expect(page.getByText(/Vektor-Index:/i)).toBeVisible();
  });
});
