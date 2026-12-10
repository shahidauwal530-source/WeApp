const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const admin = require('firebase-admin');

const FIREBASE_PROJECT_ID = (process.env.FIREBASE_PROJECT_ID || 'weapp-33ef6').trim() || 'weapp-33ef6';

let hasServiceAccount = false;

function loadServiceAccountCredential() {
  const inlineJson = (process.env.FIREBASE_SERVICE_ACCOUNT_JSON || '').trim();
  if (inlineJson) {
    try {
      const parsed = JSON.parse(inlineJson);
      if (parsed && parsed.project_id && parsed.private_key && parsed.client_email) {
        return parsed;
      }
    } catch (err) {
      console.warn('[FIREBASE] Invalid FIREBASE_SERVICE_ACCOUNT_JSON:', err.message);
    }
  }

  const candidatePaths = [
    process.env.GOOGLE_APPLICATION_CREDENTIALS,
    path.resolve(process.cwd(), 'serviceAccountKey.json'),
    path.resolve(__dirname, '../../serviceAccountKey.json'),
    path.resolve(__dirname, '../../../serviceAccountKey.json')
  ].filter(Boolean);

  for (const candidate of candidatePaths) {
    try {
      if (fs.existsSync(candidate)) {
        const raw = fs.readFileSync(candidate, 'utf8');
        const parsed = JSON.parse(raw);
        if (parsed && parsed.project_id && parsed.private_key && parsed.client_email) {
          return parsed;
        }
      }
    } catch (err) {
      console.warn(`[FIREBASE] Failed reading service account at ${candidate}:`, err.message);
    }
  }
  return null;
}

if (!admin.apps.length) {
  const serviceAccount = loadServiceAccountCredential();
  if (serviceAccount) {
    admin.initializeApp({
      credential: admin.credential.cert(serviceAccount),
      projectId: serviceAccount.project_id || FIREBASE_PROJECT_ID
    });
    hasServiceAccount = true;
    console.log(`[FIREBASE] Admin SDK initialized with service account for ${serviceAccount.project_id || FIREBASE_PROJECT_ID}`);
  } else {
    admin.initializeApp({ projectId: FIREBASE_PROJECT_ID });
    console.warn(`[FIREBASE] Admin SDK initialized without serviceAccountKey.json (projectId=${FIREBASE_PROJECT_ID}). Using public cert fallback for ID token verification.`);
  }
} else {
  hasServiceAccount = true;
}

let cachedCerts = { certs: null, expiresAt: 0 };

async function getFirebasePublicCerts() {
  if (cachedCerts.certs && Date.now() < cachedCerts.expiresAt) {
    return cachedCerts.certs;
  }
  const resp = await fetch('https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com', {
    signal: AbortSignal.timeout(10000)
  });
  if (!resp.ok) {
    throw new Error('Unable to fetch Firebase public verification certificates.');
  }
  const certs = await resp.json();
  const cacheControl = resp.headers.get('cache-control') || '';
  const maxAgeMatch = cacheControl.match(/max-age=(\d+)/i);
  const ttlMs = (maxAgeMatch ? Number(maxAgeMatch[1]) : 3600) * 1000;
  cachedCerts = { certs, expiresAt: Date.now() + ttlMs };
  return certs;
}

function decodeBase64UrlJson(segment) {
  const padded = segment.replace(/-/g, '+').replace(/_/g, '/').padEnd(Math.ceil(segment.length / 4) * 4, '=');
  return JSON.parse(Buffer.from(padded, 'base64').toString('utf8'));
}

async function verifyIdTokenWithPublicCerts(idToken) {
  const parts = idToken.split('.');
  if (parts.length !== 3) {
    throw new Error('Invalid Firebase ID token format.');
  }
  const header = decodeBase64UrlJson(parts[0]);
  const payload = decodeBase64UrlJson(parts[1]);
  if (header.alg !== 'RS256' || !header.kid) {
    throw new Error('Unsupported Firebase token algorithm.');
  }
  const certs = await getFirebasePublicCerts();
  const certPem = certs[header.kid];
  if (!certPem) {
    throw new Error('Firebase signing certificate not found.');
  }
  const sigBuf = Buffer.from(
    parts[2].replace(/-/g, '+').replace(/_/g, '/').padEnd(Math.ceil(parts[2].length / 4) * 4, '='),
    'base64'
  );
  const verifier = crypto.createVerify('RSA-SHA256');
  verifier.update(`${parts[0]}.${parts[1]}`);
  if (!verifier.verify(certPem, sigBuf)) {
    throw new Error('Invalid Firebase token signature.');
  }

  const allowedProjects = FIREBASE_PROJECT_ID.split(',').map((s) => s.trim()).filter(Boolean);
  const nowMs = Date.now();
  const expMs = Number(payload.exp || 0) * 1000;
  const iatMs = Number(payload.iat || 0) * 1000;
  const projectMatched = allowedProjects.some(
    (pid) => payload.aud === pid && payload.iss === `https://securetoken.google.com/${pid}`
  );
  if (!projectMatched || expMs <= nowMs || iatMs > nowMs + 60_000 || !payload.sub) {
    throw new Error('Firebase ID token expired or invalid for this project.');
  }
  return {
    ...payload,
    uid: String(payload.sub)
  };
}

async function verifyFirebaseIdTokenStrict(idToken) {
  const token = typeof idToken === 'string' ? idToken.trim() : '';
  if (!token) {
    throw new Error('Missing Firebase ID token.');
  }
  if (hasServiceAccount) {
    return admin.auth().verifyIdToken(token, true);
  }
  return verifyIdTokenWithPublicCerts(token);
}

module.exports = {
  admin,
  FIREBASE_PROJECT_ID,
  hasServiceAccount,
  verifyFirebaseIdTokenStrict
};
