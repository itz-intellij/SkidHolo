import fs from 'node:fs';
import { formatGitHubEvent, sendNotification } from './format.mjs';
const event = String(process.env.GITHUB_EVENT_NAME || '').trim();
const eventPath = String(process.env.GITHUB_EVENT_PATH || '').trim();
const config = {
  discordWebhookUrl: String(process.env.DISCORD_WEBHOOK_URL || '').trim(),
  discordBotToken: String(process.env.DISCORD_BOT_TOKEN || '').trim(),
  discordChannelId: String(process.env.DISCORD_CHANNEL_ID || '').trim(),
  telegramBotToken: String(process.env.TELEGRAM_BOT_TOKEN || '').trim(),
  telegramChatId: String(process.env.TELEGRAM_CHAT_ID || '').trim(),
  botName: String(process.env.BOT_NAME || 'GitHub Status').trim(),
  botAvatarUrl: String(process.env.BOT_AVATAR_URL || '').trim(),
};

if (!config.discordWebhookUrl && !(config.discordBotToken && config.discordChannelId) && !(config.telegramBotToken && config.telegramChatId)) {
  console.log('No notification secrets configured; skipping.');
  process.exit(0);
}

if (!event || !eventPath || !fs.existsSync(eventPath)) {
  console.error('Missing GITHUB_EVENT_NAME or GITHUB_EVENT_PATH');
  process.exit(1);
}

const ignoreBranches = String(process.env.IGNORE_BRANCHES || '')
  .split(',')
  .map((s) => s.trim())
  .filter(Boolean);

const payload = JSON.parse(fs.readFileSync(eventPath, 'utf8'));
const formatted = formatGitHubEvent(event, payload, { ignoreBranches });
if (!formatted) {
  console.log(`Event "${event}" ignored.`);
  process.exit(0);
}
const result = await sendNotification(formatted, config);
console.log(`Delivered "${formatted.summary}" via ${result.delivered.join(', ')}`);
