import crypto from 'node:crypto';
// mini bot i use for all my projects :P
const COLORS = {
  gold: 0xd4af37,
  green: 0x22c55e,
  blue: 0x3b82f6,
  purple: 0x8b5cf6,
  red: 0xef4444,
  amber: 0xf59e0b,
  cyan: 0x06b6d4,
  slate: 0x64748b,
};
function clip(str, max) {
  const s = String(str ?? '').trim();
  if (!s) return '';
  return s.length > max ? s.slice(0, max - 1) + '…' : s;
}
function escHtml(str) {
  return String(str ?? '').replace(/[&<>]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;' }[c]));
}

function actorInfo(payload) {
  const u = payload.sender || payload.pusher || {};
  return {
    name: u.login || u.name || 'github',
    url: u.html_url || (u.login ? `https://github.com/${u.login}` : undefined),
    icon_url: u.avatar_url || undefined,
  };
}

function repoFooter(payload, extra) {
  const name = payload.repository?.full_name || 'GitHub';
  return { text: extra ? `${name} • ${extra}` : name };
}
export function verifyGitHubSignature(rawBody, signatureHeader, secret) {
  if (!secret || typeof signatureHeader !== 'string') return false;
  if (!signatureHeader.startsWith('sha256=')) return false;
  const expected = Buffer.from('sha256=' + crypto.createHmac('sha256', secret).update(rawBody).digest('hex'), 'utf8');
  const actual = Buffer.from(signatureHeader.trim(), 'utf8');
  if (expected.length !== actual.length) return false;
  return crypto.timingSafeEqual(expected, actual);
}

export function formatGitHubEvent(event, payload, opts = {}) {
  if (!event || !payload || typeof payload !== 'object') return null;
  const repo = payload.repository?.full_name || 'repository';
  const repoUrl = payload.repository?.html_url || 'https://github.com';
  const author = actorInfo(payload);
  const ts = new Date().toISOString();
  const ignoreBranches = Array.isArray(opts.ignoreBranches) ? opts.ignoreBranches : [];

  if (event === 'ping') {
    return {
      summary: `GitHub webhook connected for ${repo}`,
      embed: {
        title: `Webhook Connected: ${repo}`,
        url: repoUrl,
        description: clip(payload.zen || 'Webhook handshake succeeded.', 240),
        color: COLORS.green,
        author,
        footer: repoFooter(payload, `hook #${payload.hook_id || ''}`),
        timestamp: ts,
      },
    };
  }

  if (event === 'push') {
    const ref = String(payload.ref || '');
    const branch = ref.replace(/^refs\/heads\//, '').replace(/^refs\/tags\//, '');
    if (ignoreBranches.includes(branch)) return null;
    if (payload.deleted && (!payload.commits || payload.commits.length === 0)) return null;
    const commits = Array.isArray(payload.commits) ? payload.commits : [];
    const total = commits.length;
    const added = new Set();
    const modified = new Set();
    const removed = new Set();
    for (const c of commits) {
      (c.added || []).forEach((f) => added.add(f));
      (c.modified || []).forEach((f) => modified.add(f));
      (c.removed || []).forEach((f) => removed.add(f));
    }
    const lines = commits.slice(0, 10).map((c) => {
      const sha = String(c.id || '').slice(0, 7);
      const firstLine = clip(String(c.message || '').split('\n')[0], 78);
      const who = c.author?.username || c.author?.name || author.name;
      const link = c.url ? `[\`${sha}\`](${c.url})` : `\`${sha}\``;
      return `${link} ${firstLine} — *${who}*`;
    });
    if (total > 10) lines.push(`*+${total - 10} more commit(s)*`);
    const forceTag = payload.forced ? ' [FORCE PUSH]' : '';
    const title = `[${repo}:${branch}] ${total} new commit${total === 1 ? '' : 's'}${forceTag}`;
    const fields = [];
    if (added.size || modified.size || removed.size) {
      fields.push({
        name: 'Files Changed',
        value: `+${added.size} added • ~${modified.size} modified • -${removed.size} removed`,
        inline: true,
      });
    }
    fields.push({ name: 'Branch', value: `\`${branch}\``, inline: true });
    return {
      summary: `${title} by ${author.name}`,
      embed: {
        title: clip(title, 250),
        url: payload.compare || repoUrl,
        description: lines.length ? lines.join('\n') : 'Empty push / branch update.',
        color: payload.forced ? COLORS.amber : COLORS.gold,
        author,
        fields,
        footer: repoFooter(payload, 'push'),
        timestamp: ts,
      },
    };
  }

  if (event === 'pull_request') {
    const pr = payload.pull_request;
    if (!pr) return null;
    const action = String(payload.action || '');
    const allowed = ['opened', 'reopened', 'closed', 'ready_for_review', 'converted_to_draft', 'synchronize'];
    if (!allowed.includes(action)) return null;
    const merged = action === 'closed' && Boolean(pr.merged);
    const stateLabel = merged
      ? 'Merged'
      : action === 'opened'
        ? (pr.draft ? 'Draft Opened' : 'Opened')
        : action === 'reopened'
          ? 'Reopened'
          : action === 'ready_for_review'
            ? 'Ready for Review'
            : action === 'converted_to_draft'
              ? 'Converted to Draft'
              : action === 'synchronize'
                ? 'Updated Commits'
                : 'Closed';
    const color = merged
      ? COLORS.purple
      : action === 'closed'
        ? COLORS.red
        : action === 'opened' || action === 'reopened'
          ? COLORS.green
          : COLORS.blue;
    const base = pr.base?.ref || 'main';
    const head = pr.head?.ref || 'branch';
    const labels = Array.isArray(pr.labels) ? pr.labels.map((l) => `\`${l.name}\``).slice(0, 6) : [];
    const fields = [
      { name: 'Branches', value: `\`${base}\` ← \`${head}\``, inline: true },
    ];
    if (typeof pr.additions === 'number' && typeof pr.deletions === 'number') {
      fields.push({
        name: 'Diff',
        value: `+${pr.additions} / -${pr.deletions} (${pr.changed_files ?? 0} files)`,
        inline: true,
      });
    }
    if (labels.length) {
      fields.push({ name: 'Labels', value: labels.join(' '), inline: false });
    }
    const title = `PR #${pr.number} ${stateLabel}: ${pr.title}`;
    return {
      summary: `[${repo}] ${title} by ${author.name}`,
      embed: {
        title: clip(title, 250),
        url: pr.html_url || repoUrl,
        description: clip(pr.body || '', 360) || undefined,
        color,
        author,
        fields,
        footer: repoFooter(payload, 'pull_request'),
        timestamp: ts,
      },
    };
  }

  if (event === 'pull_request_review') {
    const rev = payload.review;
    const pr = payload.pull_request;
    if (!rev || !pr || payload.action !== 'submitted') return null;
    const st = String(rev.state || '').toLowerCase();
    const map = {
      approved: ['Approved', COLORS.green],
      changes_requested: ['Changes Requested', COLORS.red],
      commented: ['Reviewed', COLORS.blue],
    };
    const [label, color] = map[st] || ['Reviewed', COLORS.slate];
    if (st === 'commented' && !String(rev.body || '').trim()) return null;
    const title = `PR #${pr.number} ${label}: ${pr.title}`;
    return {
      summary: `[${repo}] ${title} by ${author.name}`,
      embed: {
        title: clip(title, 250),
        url: rev.html_url || pr.html_url || repoUrl,
        description: clip(rev.body || '', 360) || undefined,
        color,
        author,
        footer: repoFooter(payload, 'pull_request_review'),
        timestamp: ts,
      },
    };
  }

  if (event === 'issues') {
    const iss = payload.issue;
    const action = String(payload.action || '');
    if (!iss || !['opened', 'closed', 'reopened'].includes(action)) return null;
    const color = action === 'opened' ? COLORS.amber : action === 'closed' ? COLORS.green : COLORS.blue;
    const title = `Issue #${iss.number} ${action}: ${iss.title}`;
    return {
      summary: `[${repo}] ${title} by ${author.name}`,
      embed: {
        title: clip(title, 250),
        url: iss.html_url || repoUrl,
        description: clip(iss.body || '', 320) || undefined,
        color,
        author,
        footer: repoFooter(payload, 'issues'),
        timestamp: ts,
      },
    };
  }

  if (event === 'issue_comment') {
    const iss = payload.issue;
    const cmt = payload.comment;
    if (!iss || !cmt || payload.action !== 'created') return null;
    const kind = iss.pull_request ? 'PR' : 'Issue';
    const title = `Comment on ${kind} #${iss.number}: ${iss.title}`;
    return {
      summary: `[${repo}] ${title} by ${author.name}`,
      embed: {
        title: clip(title, 250),
        url: cmt.html_url || iss.html_url || repoUrl,
        description: clip(cmt.body || '', 360),
        color: COLORS.cyan,
        author,
        footer: repoFooter(payload, 'comment'),
        timestamp: ts,
      },
    };
  }

  if (event === 'release') {
    const rel = payload.release;
    if (!rel || !['published', 'prereleased'].includes(String(payload.action || ''))) return null;
    const title = `Release ${rel.tag_name}${rel.name && rel.name !== rel.tag_name ? ` — ${rel.name}` : ''}`;
    return {
      summary: `[${repo}] ${title}`,
      embed: {
        title: clip(title, 250),
        url: rel.html_url || repoUrl,
        description: clip(rel.body || '', 500) || undefined,
        color: rel.prerelease ? COLORS.amber : COLORS.green,
        author,
        fields: [{ name: 'Target', value: `\`${rel.target_commitish || 'main'}\``, inline: true }],
        footer: repoFooter(payload, rel.prerelease ? 'pre-release' : 'release'),
        timestamp: ts,
      },
    };
  }

  if (event === 'create' || event === 'delete') {
    const refType = payload.ref_type || 'branch';
    const refName = payload.ref || '';
    if (!refName || ignoreBranches.includes(refName)) return null;
    const verb = event === 'create' ? 'Created' : 'Deleted';
    const title = `${verb} ${refType} \`${refName}\``;
    return {
      summary: `[${repo}] ${verb} ${refType} ${refName} by ${author.name}`,
      embed: {
        title: clip(`${repo}: ${verb} ${refType} ${refName}`, 250),
        url: repoUrl,
        description: `${verb} ${refType} \`${refName}\``,
        color: event === 'create' ? COLORS.cyan : COLORS.red,
        author,
        footer: repoFooter(payload, event),
        timestamp: ts,
      },
    };
  }

  if (event === 'workflow_run') {
    const wf = payload.workflow_run;
    if (!wf || payload.action !== 'completed') return null;
    const conclusion = String(wf.conclusion || 'unknown').toLowerCase();
    const color = conclusion === 'success'
      ? COLORS.green
      : conclusion === 'cancelled' || conclusion === 'skipped'
        ? COLORS.amber
        : COLORS.red;
    const title = `CI ${conclusion.toUpperCase()}: ${wf.name} #${wf.run_number || ''}`;
    return {
      summary: `[${repo}] ${title} (${wf.head_branch || ''})`,
      embed: {
        title: clip(title, 250),
        url: wf.html_url || repoUrl,
        color,
        author,
        fields: [
          { name: 'Branch', value: `\`${wf.head_branch || 'main'}\``, inline: true },
          { name: 'Commit', value: `\`${String(wf.head_sha || '').slice(0, 7)}\``, inline: true },
          { name: 'Status', value: conclusion, inline: true },
        ],
        footer: repoFooter(payload, 'workflow_run'),
        timestamp: ts,
      },
    };
  }

  if (event === 'star' && payload.action === 'created') {
    const stars = payload.repository?.stargazers_count ?? '';
    return {
      summary: `${author.name} starred ${repo}`,
      embed: {
        title: `New Star on ${repo}`,
        url: repoUrl,
        description: `Total stars: **${stars}**`,
        color: COLORS.gold,
        author,
        footer: repoFooter(payload, 'star'),
        timestamp: ts,
      },
    };
  }

  if (event === 'fork' && payload.forkee) {
    return {
      summary: `${author.name} forked ${repo}`,
      embed: {
        title: `Forked: ${payload.forkee.full_name}`,
        url: payload.forkee.html_url || repoUrl,
        color: COLORS.cyan,
        author,
        footer: repoFooter(payload, 'fork'),
        timestamp: ts,
      },
    };
  }

  return null;
}

async function fetchWithRetry(url, init, retries = 2) {
  for (let attempt = 0; attempt <= retries; attempt++) {
    const res = await fetch(url, init);
    if (res.status === 429 && attempt < retries) {
      const retrySec = Number(res.headers.get('retry-after') || 1);
      await new Promise((r) => setTimeout(r, Math.min(10000, Math.max(500, retrySec * 1000))));
      continue;
    }
    return res;
  }
}

export async function sendNotification(formatted, config) {
  if (!formatted) return { delivered: [] };
  const delivered = [];
  const embed = formatted.embed;

  if (config.discordWebhookUrl) {
    const body = {
      username: config.botName || 'GitHub Status',
      avatar_url: config.botAvatarUrl || undefined,
      embeds: [embed],
    };
    const res = await fetchWithRetry(config.discordWebhookUrl, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    });
    if (!res.ok) {
      const txt = await res.text().catch(() => '');
      throw new Error(`Discord webhook HTTP ${res.status}: ${clip(txt, 200)}`);
    }
    delivered.push('discord_webhook');
  }

  if (config.discordBotToken && config.discordChannelId) {
    const url = `https://discord.com/api/v10/channels/${encodeURIComponent(config.discordChannelId)}/messages`;
    const res = await fetchWithRetry(url, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bot ${config.discordBotToken}`,
      },
      body: JSON.stringify({ embeds: [embed] }),
    });
    if (!res.ok) {
      const txt = await res.text().catch(() => '');
      throw new Error(`Discord Bot API HTTP ${res.status}: ${clip(txt, 200)}`);
    }
    delivered.push('discord_bot');
  }

  if (config.telegramBotToken && config.telegramChatId) {
    const lines = [
      `<b>${escHtml(embed.title || formatted.summary)}</b>`,
      embed.description ? escHtml(embed.description) : '',
      embed.url ? escHtml(embed.url) : '',
    ].filter(Boolean);
    const url = `https://api.telegram.org/bot${encodeURIComponent(config.telegramBotToken)}/sendMessage`;
    const res = await fetchWithRetry(url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        chat_id: config.telegramChatId,
        text: lines.join('\n\n'),
        parse_mode: 'HTML',
        disable_web_page_preview: true,
      }),
    });
    if (!res.ok) {
      const txt = await res.text().catch(() => '');
      throw new Error(`Telegram API HTTP ${res.status}: ${clip(txt, 200)}`);
    }
    delivered.push('telegram');
  }

  return { delivered };
}
