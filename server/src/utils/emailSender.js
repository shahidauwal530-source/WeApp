const net = require('net');
const tls = require('tls');

function isValidEnvSecret(val) {
  const s = String(val || '').trim();
  return Boolean(s && !s.startsWith('YOUR_') && !s.startsWith('MY_'));
}

function firstValidEnv(names) {
  for (const name of names) {
    const val = (process.env[name] || '').trim();
    if (isValidEnvSecret(val)) return val;
  }
  return '';
}

function extractBareEmail(rawAddress) {
  const s = String(rawAddress || '').trim();
  const angleMatch = s.match(/<([^<>\s]+@[^<>\s]+)>/);
  if (angleMatch) return angleMatch[1].trim();
  return s.replace(/^<|>$/g, '').trim();
}

function wrapBase64(str) {
  const encoded = Buffer.from(String(str || ''), 'utf8').toString('base64');
  return (encoded.match(/.{1,76}/g) || ['']).join('\r\n');
}

function normalizeSmtpPassword(host, rawPass) {
  const trimmed = String(rawPass || '').trim();
  if (/gmail\.com$/i.test(host) && /^[a-zA-Z0-9]{4}(?: [a-zA-Z0-9]{4}){3}$/.test(trimmed)) {
    return trimmed.replace(/\s+/g, '');
  }
  return trimmed;
}

function inferSmtpHost(explicitHost, userEmail) {
  if (explicitHost) return explicitHost;
  const lower = String(userEmail || '').toLowerCase();
  if (lower.endsWith('@gmail.com') || lower.endsWith('@googlemail.com')) return 'smtp.gmail.com';
  if (lower.endsWith('@outlook.com') || lower.endsWith('@hotmail.com') || lower.endsWith('@live.com')) {
    return 'smtp.office365.com';
  }
  if (lower.endsWith('@zoho.com') || lower.endsWith('@zohomail.com')) return 'smtp.zoho.com';
  if (lower.endsWith('@yahoo.com')) return 'smtp.mail.yahoo.com';
  return '';
}

function buildOtpEmailPayload(code, purpose, language) {
  const isReset = purpose === 'reset_password';
  const is2fa = purpose === '2fa_login';
  const subject = isReset
    ? (language === 'ha' ? `Lambar Sake Saita Kalmar Sirri: ${code}` : `WeApp Password Reset Code: ${code}`)
    : is2fa
      ? (language === 'ha' ? `Lambar Tsaro ta 2FA WeApp: ${code}` : `WeApp Two-Factor Login Code: ${code}`)
      : (language === 'ha' ? `Lambar Tabbatarwa ta WeApp: ${code}` : `Your WeApp Verification Code: ${code}`);

  const heading = isReset
    ? (language === 'ha' ? 'Sake Saita Kalmar Sirri' : 'Password Reset Code')
    : is2fa
      ? (language === 'ha' ? 'Tabbatar da Shiga (2FA)' : 'Two-Factor Authentication (2FA)')
      : (language === 'ha' ? 'Tabbatar da Asusun WeApp' : 'Verify Your WeApp Account');

  const intro = isReset
    ? (language === 'ha' ? 'Ga lambar sake saita kalmar sirrinka mai lambobi 6:' : 'Use this 6-digit code to reset your WeApp password:')
    : is2fa
      ? (language === 'ha' ? 'Ga lambar tsaro ta shiga asusun WeApp mai lambobi 6:' : 'Enter this 6-digit 2FA security code to complete your WeApp sign-in:')
      : (language === 'ha' ? 'Ga lambar tabbatarwa ta WeApp mai lambobi 6:' : 'Your 6-digit WeApp verification code:');

  const expiryText = language === 'ha'
    ? 'Lambar za ta kare cikin minti 10. Kada ka raba ta da kowa.'
    : 'Expires in 10 minutes. Never share this code with anyone.';

  const html = `<div style="font-family:Arial,sans-serif;max-width:480px;margin:0 auto;padding:24px;background:#ffffff;color:#0f172a;border:1px solid #e2e8f0;border-radius:16px;"><h2 style="color:#7C3AED;margin-top:0;">${heading}</h2><p>${intro}</p><div style="font-size:32px;font-weight:bold;letter-spacing:8px;padding:16px;background:#f8fafc;border-radius:12px;text-align:center;color:#7C3AED;">${code}</div><p style="font-size:13px;color:#475569;margin-bottom:0;">${expiryText}</p></div>`;
  const text = `${heading}\n\n${intro} ${code}\n\n${expiryText}`;

  return { subject, html, text };
}

async function sendViaResend({ toEmail, subject, html, text }) {
  const apiKey = firstValidEnv(['RESEND_API_KEY']);
  if (!apiKey) {
    return { configured: false, sent: false };
  }
  const rawFrom =
    firstValidEnv(['RESEND_FROM_EMAIL', 'EMAIL_FROM', 'MAIL_FROM', 'FROM_EMAIL']) || 'onboarding@resend.dev';
  const fromHeader = rawFrom.includes('<') ? rawFrom : `WeApp Security <${rawFrom}>`;

  const resp = await fetch('https://api.resend.com/emails', {
    method: 'POST',
    signal: AbortSignal.timeout(15000),
    headers: {
      Authorization: `Bearer ${apiKey}`,
      'Content-Type': 'application/json'
    },
    body: JSON.stringify({
      from: fromHeader,
      to: [toEmail],
      subject,
      html,
      text
    })
  });

  if (resp.ok) {
    return { configured: true, sent: true, provider: 'resend' };
  }
  const errText = await resp.text().catch(() => '');
  const sandboxBlocked =
    (resp.status === 403 || resp.status === 422) &&
    /testing email|verify a domain|resend\.dev/i.test(errText);
  return {
    configured: true,
    sent: false,
    provider: 'resend',
    reason: sandboxBlocked
      ? 'Resend sandbox blocks sending to external emails without a verified domain. Set RESEND_FROM_EMAIL on a verified domain, or configure BREVO_API_KEY / Gmail SMTP on Render.'
      : `Resend delivery failed (${resp.status}). ${errText.slice(0, 120)}`
  };
}

async function sendViaBrevo({ toEmail, subject, html, text }) {
  const apiKey = firstValidEnv(['BREVO_API_KEY']);
  if (!apiKey) {
    return { configured: false, sent: false };
  }
  const rawSender = firstValidEnv([
    'BREVO_FROM_EMAIL',
    'EMAIL_FROM',
    'MAIL_FROM',
    'FROM_EMAIL',
    'SMTP_USER',
    'GMAIL_USER',
    'EMAIL_USER'
  ]);
  const senderEmail = extractBareEmail(rawSender);
  if (!senderEmail || !senderEmail.includes('@')) {
    return {
      configured: true,
      sent: false,
      provider: 'brevo',
      reason: 'BREVO_FROM_EMAIL (or EMAIL_FROM) must be set to your verified Brevo sender email.'
    };
  }

  const resp = await fetch('https://api.brevo.com/v3/smtp/email', {
    method: 'POST',
    signal: AbortSignal.timeout(15000),
    headers: {
      'api-key': apiKey,
      'Content-Type': 'application/json',
      Accept: 'application/json'
    },
    body: JSON.stringify({
      sender: { name: 'WeApp Security', email: senderEmail },
      to: [{ email: toEmail }],
      subject,
      htmlContent: html,
      textContent: text
    })
  });

  if (resp.ok) {
    return { configured: true, sent: true, provider: 'brevo' };
  }
  const errText = await resp.text().catch(() => '');
  return {
    configured: true,
    sent: false,
    provider: 'brevo',
    reason: `Brevo delivery failed (${resp.status}). ${errText.slice(0, 120)}`
  };
}

async function sendViaSendGrid({ toEmail, subject, html, text }) {
  const apiKey = firstValidEnv(['SENDGRID_API_KEY']);
  if (!apiKey) {
    return { configured: false, sent: false };
  }
  const rawSender = firstValidEnv([
    'SENDGRID_FROM_EMAIL',
    'EMAIL_FROM',
    'MAIL_FROM',
    'FROM_EMAIL'
  ]);
  const senderEmail = extractBareEmail(rawSender);
  if (!senderEmail || !senderEmail.includes('@')) {
    return {
      configured: true,
      sent: false,
      provider: 'sendgrid',
      reason: 'SENDGRID_FROM_EMAIL (or EMAIL_FROM) must be set to your verified SendGrid sender email.'
    };
  }

  const resp = await fetch('https://api.sendgrid.com/v3/mail/send', {
    method: 'POST',
    signal: AbortSignal.timeout(15000),
    headers: {
      Authorization: `Bearer ${apiKey}`,
      'Content-Type': 'application/json'
    },
    body: JSON.stringify({
      personalizations: [{ to: [{ email: toEmail }] }],
      from: { email: senderEmail, name: 'WeApp Security' },
      subject,
      content: [
        { type: 'text/plain', value: text },
        { type: 'text/html', value: html }
      ]
    })
  });

  if (resp.ok) {
    return { configured: true, sent: true, provider: 'sendgrid' };
  }
  const errText = await resp.text().catch(() => '');
  return {
    configured: true,
    sent: false,
    provider: 'sendgrid',
    reason: `SendGrid delivery failed (${resp.status}). ${errText.slice(0, 120)}`
  };
}

function createSmtpLineReader(socket) {
  let buffer = '';
  const waiters = [];

  function flush() {
    while (waiters.length > 0) {
      const lines = buffer.split(/\r?\n/);
      const incomplete = lines.pop();
      let completedIdx = -1;
      for (let i = 0; i < lines.length; i += 1) {
        if (/^\d{3} /.test(lines[i])) {
          completedIdx = i;
          break;
        }
      }
      if (completedIdx === -1) break;
      const responseLines = lines.slice(0, completedIdx + 1);
      const remaining = lines.slice(completedIdx + 1);
      buffer = remaining.concat(incomplete || '').join('\r\n');
      const code = Number(responseLines[responseLines.length - 1].slice(0, 3));
      const waiter = waiters.shift();
      waiter.resolve({ code, text: responseLines.join('\n') });
    }
  }

  function onData(chunk) {
    buffer += chunk.toString('utf8');
    flush();
  }

  function onError(err) {
    while (waiters.length > 0) {
      waiters.shift().reject(err);
    }
  }

  socket.on('data', onData);
  socket.on('error', onError);
  socket.on('close', () => onError(new Error('SMTP connection closed unexpectedly.')));

  return {
    readResponse(timeoutMs = 8000) {
      return new Promise((resolve, reject) => {
        const timer = setTimeout(() => {
          reject(new Error('SMTP server timed out waiting for response.'));
        }, timeoutMs);
        waiters.push({
          resolve: (res) => {
            clearTimeout(timer);
            resolve(res);
          },
          reject: (err) => {
            clearTimeout(timer);
            reject(err);
          }
        });
        flush();
      });
    },
    detach() {
      socket.off('data', onData);
      socket.off('error', onError);
    }
  };
}

async function attemptSmtpDelivery({ host, port, useImplicitTls, user, pass, bareFromEmail, fromHeader, toEmail, subject, html, text }) {
  let socket;
  try {
    socket = await new Promise((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error('SMTP connection timed out.')), 7000);
      const sock = useImplicitTls
        ? tls.connect({ host, port, servername: host, family: 4 }, () => { clearTimeout(timer); resolve(sock); })
        : net.connect({ host, port, family: 4 }, () => { clearTimeout(timer); resolve(sock); });
      sock.once('error', (err) => {
        clearTimeout(timer);
        reject(err);
      });
    });

    let reader = createSmtpLineReader(socket);
    const expectCode = async (expectedCodes, stepName) => {
      const res = await reader.readResponse();
      if (!expectedCodes.includes(res.code)) {
        throw new Error(`SMTP ${stepName} failed (${res.code}): ${res.text.slice(0, 120)}`);
      }
      return res;
    };
    const sendCmd = async (cmd, expectedCodes, stepName) => {
      socket.write(`${cmd}\r\n`);
      return expectCode(expectedCodes, stepName);
    };

    await expectCode([220], 'greeting');
    const ehloRes = await sendCmd('EHLO weapp.local', [250], 'EHLO');

    if (!useImplicitTls && /STARTTLS/i.test(ehloRes.text)) {
      await sendCmd('STARTTLS', [220], 'STARTTLS');
      reader.detach();
      socket = await new Promise((resolve, reject) => {
        const tlsSock = tls.connect({ socket, servername: host }, () => resolve(tlsSock));
        tlsSock.once('error', reject);
      });
      reader = createSmtpLineReader(socket);
      await sendCmd('EHLO weapp.local', [250], 'EHLO after STARTTLS');
    }

    await sendCmd('AUTH LOGIN', [334], 'AUTH LOGIN');
    await sendCmd(Buffer.from(user, 'utf8').toString('base64'), [334], 'SMTP user');
    await sendCmd(Buffer.from(pass, 'utf8').toString('base64'), [235], 'SMTP password');
    await sendCmd(`MAIL FROM:<${bareFromEmail}>`, [250], 'MAIL FROM');
    await sendCmd(`RCPT TO:<${toEmail}>`, [250, 251], 'RCPT TO');
    await sendCmd('DATA', [354], 'DATA');

    const boundary = `weapp_otp_${Date.now().toString(36)}`;
    const safeSubject = `=?UTF-8?B?${Buffer.from(subject, 'utf8').toString('base64')}?=`;
    const bodyLines = [
      `From: ${fromHeader}`,
      `To: <${toEmail}>`,
      `Subject: ${safeSubject}`,
      'MIME-Version: 1.0',
      `Content-Type: multipart/alternative; boundary="${boundary}"`,
      '',
      `--${boundary}`,
      'Content-Type: text/plain; charset="UTF-8"',
      'Content-Transfer-Encoding: base64',
      '',
      wrapBase64(text),
      '',
      `--${boundary}`,
      'Content-Type: text/html; charset="UTF-8"',
      'Content-Transfer-Encoding: base64',
      '',
      wrapBase64(html),
      '',
      `--${boundary}--`,
      '.'
    ].join('\r\n');

    socket.write(`${bodyLines}\r\n`);
    await expectCode([250], 'DATA end');
    socket.write('QUIT\r\n');
    socket.end();
    return { configured: true, sent: true, provider: 'smtp' };
  } catch (err) {
    if (socket && !socket.destroyed) socket.destroy();
    return {
      configured: true,
      sent: false,
      provider: 'smtp',
      reason: err && err.message ? err.message : 'SMTP delivery failed.'
    };
  }
}

async function sendViaSmtp({ toEmail, subject, html, text }) {
  const user = firstValidEnv(['SMTP_USER', 'GMAIL_USER', 'EMAIL_USER', 'MAIL_USER']);
  const rawPass = firstValidEnv(['SMTP_PASS', 'GMAIL_APP_PASSWORD', 'GMAIL_PASS', 'EMAIL_PASS', 'MAIL_PASS']);
  if (!user || !rawPass) {
    return { configured: false, sent: false };
  }

  const explicitHost = firstValidEnv(['SMTP_HOST', 'MAIL_HOST']);
  const host = inferSmtpHost(explicitHost, user);
  if (!host) {
    return {
      configured: true,
      sent: false,
      provider: 'smtp',
      reason: 'SMTP_HOST is required when using non-Gmail SMTP credentials.'
    };
  }

  const pass = normalizeSmtpPassword(host, rawPass);
  const explicitPort = Number(process.env.SMTP_PORT || process.env.MAIL_PORT) || 0;
  const port = explicitPort || 465;
  const useImplicitTls = String(process.env.SMTP_SECURE || (port === 465 ? 'true' : 'false')).toLowerCase() === 'true';
  const rawFrom = firstValidEnv(['SMTP_FROM', 'EMAIL_FROM', 'MAIL_FROM', 'FROM_EMAIL']) || user;
  const bareFromEmail = extractBareEmail(rawFrom);
  const fromHeader = rawFrom.includes('<') ? rawFrom : `WeApp Security <${bareFromEmail}>`;

  const primary = await attemptSmtpDelivery({
    host,
    port,
    useImplicitTls,
    user,
    pass,
    bareFromEmail,
    fromHeader,
    toEmail,
    subject,
    html,
    text
  });
  if (primary.sent) return primary;

  // Retry on port 587 STARTTLS if port 465 failed with a connection/timeout error and port wasn't explicitly forced to 587
  if (port === 465 && /timed out|ECONNREFUSED|EHOSTUNREACH|ETIMEDOUT/i.test(primary.reason || '')) {
    const fallback587 = await attemptSmtpDelivery({
      host,
      port: 587,
      useImplicitTls: false,
      user,
      pass,
      bareFromEmail,
      fromHeader,
      toEmail,
      subject,
      html,
      text
    });
    if (fallback587.sent) return fallback587;
  }

  return primary;
}

async function sendEmailOtpMessage(toEmail, code, purpose, language) {
  const payload = { toEmail, ...buildOtpEmailPayload(code, purpose, language) };
  const resendFrom = firstValidEnv(['RESEND_FROM_EMAIL', 'EMAIL_FROM', 'MAIL_FROM', 'FROM_EMAIL']);
  const hasVerifiedResendDomain = Boolean(resendFrom && !/@resend\.dev\b/i.test(resendFrom));
  const providers = hasVerifiedResendDomain
    ? [sendViaBrevo, sendViaSendGrid, sendViaResend, sendViaSmtp]
    : [sendViaBrevo, sendViaSendGrid, sendViaSmtp, sendViaResend];
  const errors = [];

  for (const sendFn of providers) {
    try {
      const result = await sendFn(payload);
      if (result.sent) {
        return { sent: true, provider: result.provider };
      }
      if (result.configured && result.reason) {
        console.warn(`[EMAIL_PROVIDER_FAILED] provider=${result.provider} reason=${deliveryReason(result.reason)}`);
        errors.push(result.reason);
      }
    } catch (err) {
      const msg = err && err.message ? err.message : 'Unexpected email transport error.';
      console.warn(`[EMAIL_PROVIDER_ERROR] reason=${msg}`);
      errors.push(msg);
    }
  }

  if (errors.length === 0) {
    return {
      sent: false,
      reason: 'Email OTP service is not configured on the server. Add BREVO_API_KEY + BREVO_FROM_EMAIL, SENDGRID_API_KEY, RESEND_API_KEY + RESEND_FROM_EMAIL, or SMTP_USER & SMTP_PASS on Render.'
    };
  }
  return {
    sent: false,
    reason: errors[0]
  };
}

function deliveryReason(reason) {
  return String(reason || '').replace(/\s+/g, ' ').slice(0, 200);
}

module.exports = {
  buildOtpEmailPayload,
  sendEmailOtpMessage
};
