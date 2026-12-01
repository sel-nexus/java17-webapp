const { test, expect } = require('@playwright/test');

test('Java 25 board creates and renders literal hostile content', async ({ page }) => {
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  page.on('console', message => { if (message.type() === 'error') errors.push(message.text()); });
  await page.goto('http://127.0.0.1:18987/');
  await expect(page.locator('#runtimeBadge')).toContainText('Java 25');
  const payload = '<img src=x onerror=alert(1)>';
  await page.locator('#titleInput').fill(payload);
  await page.locator('#bodyInput').fill(payload);
  await page.locator('#tagInput').fill(payload);
  const response = page.waitForResponse(r => r.url().endsWith('/api/items') && r.request().method() === 'POST');
  await page.locator('#submitBtn').click();
  expect((await response).status()).toBe(201);
  await expect(page.locator('#itemsList')).toContainText(payload);
  await expect(page.locator('#itemsList img')).toHaveCount(0);
  await expect(page.locator('#itemsList')).toContainText('#' + payload);
  const data = await page.request.get('http://127.0.0.1:18987/api/items');
  const json = await data.json();
  expect(json.items.some(item => item.title === payload && item.body === payload && item.tag === payload)).toBeTruthy();
  expect(errors).toEqual([]);
});
