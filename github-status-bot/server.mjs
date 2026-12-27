import http from 'node:http';
import { formatGitHubEvent, sendNotification, verifyGitHubSignature } from './format.mjs';

const PORT = Number(process.env.PORT || 8787);
const HOST = process.env.HOST || '127.0.0.1';
const SECRET = String(process.env.GITHUB_WEBHOOK_SECRET || '');
const MAX_BODY_BYTES = 2 * 1024 * 1024;
const ALLOW_EVENTS = String(process.env.ALLOW_EVENTS || '')
  .split(',')
  .map((s) => s.trim())
  .filter(Boolean);
const IGNORE_BRANCHES = String(process.env.IGNORE_BRANCHES || '')
  .split(',')
  .map((s) => s.trim())
  .filter(Boolean);

const notifyConfig = {
  discordWebhookUrl: String(process.env.DISCORD_WEBHOOK_URL || '').trim(),
  discordBotToken: String(process.env.DISCORD_BOT_TOKEN || '').trim(),
  discordChannelId: String(process.env.DISCORD_CHANNEL_ID || '').trim(),
  telegramBotToken: String(process.env.TELEGRAM_BOT_TOKEN || '').trim(),
  telegramChatId: String(process.env.TELEGRAM_CHAT_ID || '').trim(),
  botName: String(process.env.BOT_NAME || 'GitHub Status').trim(),
  botAvatarUrl: String(process.env.BOT_AVATAR_URL || '').trim(),
};

if (!SECRET) {
  console.error('GITHUB_WEBHOOK_SECRET is required');
  process.exit(1);
}

if (!notifyConfig.discordWebhookUrl && !(notifyConfig.discordBotToken && notifyConfig.discordChannelId) && !(notifyConfig.telegramBotToken && notifyConfig.telegramChatId)) {
  console.error('Set DISCORD_WEBHOOK_URL, DISCORD_BOT_TOKEN+DISCORD_CHANNEL_ID, or TELEGRAM_BOT_TOKEN+TELEGRAM_CHAT_ID');
  process.exit(1);
}
// JACKPOT !
function readBody(req, limitBytes) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let size = 0;
    req.on('data', (chunk) => {
      size += chunk.length;
      if (size > limitBytes) {
        req.destroy();
        const err = new Error('Payload too large');
        err.status = 413;
        reject(err);
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => resolve(Buffer.concat(chunks)));
    req.on('error', reject);
  });
}

function json(res, status, data) {
  const body = JSON.stringify(data);
  res.writeHead(status, {
    'Content-Type': 'application/json',
    'Content-Length': Buffer.byteLength(body),
  });
  res.end(body);
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url || '/', `http://${req.headers.host || 'localhost'}`);

  if (req.method === 'GET' && url.pathname === '/health') {
    return json(res, 200, { ok: true, service: 'github-status-bot' });
  }

  if (req.method !== 'POST' || url.pathname !== '/webhook/github') {
    return json(res, 404, { error: 'Not found' });
  }

  let rawBody;
  try {
    rawBody = await readBody(req, MAX_BODY_BYTES);
  } catch (err) {
    return json(res, err.status || 400, { error: err.message });
  }

  const sig = req.headers['x-hub-signature-256'];
  if (!verifyGitHubSignature(rawBody, sig, SECRET)) {
    return json(res, 401, { error: 'Invalid signature' });
  }

  const event = String(req.headers['x-github-event'] || '').trim();
  const delivery = String(req.headers['x-github-delivery'] || '').trim();
  if (!event) {
    return json(res, 400, { error: 'Missing X-GitHub-Event header' });
  }

  if (ALLOW_EVENTS.length > 0 && event !== 'ping' && !ALLOW_EVENTS.includes(event)) {
    return json(res, 202, { ignored: true, reason: 'event_filtered', event });
  }

  let payload;
  try {
    payload = JSON.parse(rawBody.toString('utf8'));
  } catch {
    return json(res, 400, { error: 'Invalid JSON payload' });
  }

  const formatted = formatGitHubEvent(event, payload, { ignoreBranches: IGNORE_BRANCHES });
  if (!formatted) {
    return json(res, 202, { ignored: true, event, delivery });
  }

  json(res, 202, { accepted: true, event, delivery });

  sendNotification(formatted, notifyConfig)
    .then((r) => console.log(`[${delivery || event}] sent via ${r.delivered.join(',')}: ${formatted.summary}`))
    .catch((err) => console.error(`[${delivery || event}] delivery failed:`, err.message));
});
// debug shi
server.listen(PORT, HOST, () => {
  console.log(`github-status-bot listening on http://${HOST}:${PORT}/webhook/github`);
});
