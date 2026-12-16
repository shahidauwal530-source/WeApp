# WeApp Backend v2

Clean Node.js backend built for the WeApp Android app:
- **Database:** MongoDB (`mongoose`)
- **Images & Videos:** Cloudinary (`/api/upload`)
- **Real-Time Chat & Push Notifications:** Socket.IO (`/socket.io/`)
- **Authentication:** Continue with Google (`POST /api/auth/google`), Email/Password, Phone OTP, and Firebase token sync

## Required Environment Variables (Render / Production)
Set these securely in your hosting provider's Secrets / Environment panel (never commit `.env` secrets):

- `MONGODB_URI` — MongoDB Atlas connection string
- `JWT_SECRET` — Strong random JWT secret (32+ characters)
- `GOOGLE_CLIENT_ID` — Web/Android OAuth Client ID(s) for Continue with Google
- `CLOUDINARY_CLOUD_NAME` — Cloudinary cloud name
- `CLOUDINARY_UPLOAD_PRESET` and/or `CLOUDINARY_API_KEY` + `CLOUDINARY_API_SECRET`
- Email OTP provider (`BREVO_API_KEY` + `BREVO_FROM_EMAIL`, or `SMTP_USER` + `SMTP_PASS`, or `SENDGRID_API_KEY`, or `RESEND_API_KEY`)
- Optional: `PAYSTACK_SECRET_KEY`, `CORS_ORIGIN`, `FIREBASE_SERVICE_ACCOUNT_JSON`

## Scripts
```bash
npm install
npm run check
npm test
npm start
```
