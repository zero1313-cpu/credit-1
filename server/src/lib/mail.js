'use strict';

const nodemailer = require('nodemailer');
const config = require('../config');

let transport = null;

function getTransport() {
  if (!config.mail.enabled) return null;
  if (!transport) {
    transport = nodemailer.createTransport({
      host: config.mail.host,
      port: config.mail.port,
      secure: config.mail.secure,
      auth: config.mail.user
        ? { user: config.mail.user, pass: config.mail.pass }
        : undefined,
      pool: true,
      maxConnections: 3,
    });
  }
  return transport;
}

async function sendPasswordResetCode({ to, code, name }) {
  const activeTransport = getTransport();
  if (!activeTransport) {
    if (config.isProduction) {
      const error = new Error('Email delivery is not configured.');
      error.code = 'EMAIL_NOT_CONFIGURED';
      throw error;
    }
    console.info(`[mail:dev] password reset code for ${to}: ${code}`);
    return { delivered: false, devCode: code };
  }
  await activeTransport.sendMail({
    from: config.mail.from,
    to,
    subject: 'Credit Logger password reset code',
    text: `Hello ${name || 'there'},\n\nYour Credit Logger password reset code is ${code}.\nIt expires in 15 minutes. If you did not request it, ignore this email.\n\n— Credit Logger`,
    html: `<p>Hello ${escapeHtml(name || 'there')},</p><p>Your Credit Logger password reset code is:</p><p style="font-size:28px;letter-spacing:6px;font-weight:bold">${code}</p><p>This code expires in 15 minutes. If you did not request it, you can ignore this email.</p><p>— Credit Logger</p>`,
  });
  return { delivered: true };
}

function escapeHtml(value) {
  return String(value)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

module.exports = { sendPasswordResetCode };
