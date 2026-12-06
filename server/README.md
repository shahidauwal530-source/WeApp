# WeApp Node.js + MongoDB Atlas Backend

Backend API server for **WeApp** built with **Node.js**, **Express**, and **Mongoose (MongoDB Atlas)**.

## 1. MongoDB Atlas Setup
1. Create a free cluster at [MongoDB Atlas](https://www.mongodb.com/atlas).
2. Create a database user with **Read and Write** permissions.
3. In **Network Access**, allow your server IP (or `0.0.0.0/0` for cloud hosts like Render/Railway).
4. Copy your SRV connection string (`mongodb+srv://...`) into `MONGODB_URI`.

## 2. Local Run
```bash
cd server
cp .env.example .env
# Edit .env with your MONGODB_URI and JWT_SECRET
npm install
npm start
```

- Android Emulator connects to your local machine at `http://10.0.2.2:5000/`.
- Physical Android devices on the same Wi-Fi can connect via your computer's LAN IP or your deployed HTTPS URL using the **Server URL** dialog in WeApp.

## 3. Deploy to Cloud (Render / Railway / Fly.io)
1. Deploy the `server/` directory as a Node.js web service (`npm install` & `npm start`).
2. Add environment variables in your host dashboard:
   - `MONGODB_URI`
   - `JWT_SECRET` (random 48+ hex string)
   - Email OTP (set any one provider):
     - Gmail / Custom SMTP: `SMTP_USER`, `SMTP_PASS` (Gmail App Password), optional `SMTP_HOST` / `SMTP_PORT`
     - Brevo (300 free emails/day, no domain required): `BREVO_API_KEY`, `BREVO_FROM_EMAIL`
     - Resend (requires verified domain in `RESEND_FROM_EMAIL`): `RESEND_API_KEY`, `RESEND_FROM_EMAIL`
3. Open WeApp -> tap **Server URL** on Sign In or Settings -> enter your `https://your-service.onrender.com/` URL.
