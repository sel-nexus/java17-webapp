const { defineConfig } = require('@playwright/test');
module.exports = defineConfig({ testDir: '.', testMatch: 'java25-browser.spec.cjs', use: { channel: 'chromium', headless: true }, workers: 1, reporter: 'list' });
