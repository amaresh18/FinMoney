import { getSharedContract } from "./contract.js";

export function renderLegalPage(title, bodyHtml, supportEmail = "g.amaresh18@gmail.com") {
  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>${title} — FinMoney</title>
  <style>
    body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; background:#F6F7FB; color:#0A1222; margin:0; padding:24px; line-height:1.6; }
    main { max-width:760px; margin:0 auto; background:#FFFFFF; border:1px solid #E2E7F0; border-radius:16px; padding:28px; }
    h1 { color:#133A7C; margin-top:0; font-size:24px; }
    h2 { color:#0A1222; font-size:17px; margin-top:22px; }
    a { color:#133A7C; }
    footer { margin-top:28px; padding-top:16px; border-top:1px solid #ECEFF6; font-size:13px; color:#475569; }
  </style>
</head>
<body>
  <main>
    <h1>${title}</h1>
    ${bodyHtml}
    <footer>
      Contact Support: <a href="mailto:${supportEmail}">${supportEmail}</a> &bull;
      <a href="/legal/privacy">Privacy Policy</a> &bull;
      <a href="/legal/terms">Terms</a> &bull;
      <a href="/legal/support">Support &amp; Account Deletion</a>
    </footer>
  </main>
</body>
</html>`;
}

export function createLegalHandlers() {
  const compliance = () => getSharedContract()?.compliance || {};

  function sendHtml(res, title, bodyHtml) {
    const email = compliance().supportEmail || "g.amaresh18@gmail.com";
    res.status(200).type("html").send(renderLegalPage(title, bodyHtml, email));
  }

  function privacyHandler(_req, res) {
    const disclosure =
      compliance().financialPartnerDisclosure ||
      "Bill payments and financial services are offered via regulated partners.";
    sendHtml(
      res,
      "FinMoney Privacy Policy",
      `<p>FinMoney respects your financial privacy. Data you enter—including income, expenses, budgets, and mutual Lent &amp; Borrow ledgers—is synced securely to Google Cloud Firestore under strict per-user access controls.</p>
       <h2>Information We Process</h2>
       <ul>
         <li><strong>Account Identity:</strong> Name, email address (via Google Sign-In), and verified 10-digit mobile number for mutual Lent &amp; Borrow records.</li>
         <li><strong>Financial Records:</strong> Expenses, budgets, bills, and loan ledger entries stored privately in your account.</li>
         <li><strong>Payments:</strong> ${disclosure} FinMoney does not store raw card numbers or UPI PINs.</li>
         <li><strong>iOS &amp; Android Permissions:</strong> Camera/Photo Picker is used only when you attach a profile photo or receipt; Face ID / biometrics lock access locally on-device.</li>
       </ul>
       <h2>Account &amp; Data Deletion</h2>
       <p>You can permanently delete your account and cloud records anytime in the app under <strong>Profile &amp; Settings → Delete Account &amp; Cloud Data</strong>, or request deletion by emailing our support team.</p>`
    );
  }

  function termsHandler(_req, res) {
    const disclosure =
      compliance().financialPartnerDisclosure ||
      "Bill payments, recharges, and financial products are processed via regulated payment gateways (Razorpay) and BBPS / NBFC / banking partners.";
    sendHtml(
      res,
      "FinMoney Terms of Service",
      `<p>By using FinMoney, you agree to provide accurate account information and use expense tracking, mutual lending ledgers, and bill payment features lawfully.</p>
       <h2>Regulated Financial &amp; Payment Services</h2>
       <p>${disclosure}</p>
       <h2>Mutual Lent &amp; Borrow Ledgers</h2>
       <p>Mutual Lent &amp; Borrow entries record personal agreements between verified users and require counterparty approval before confirmation or settlement.</p>
       <h2>Convenience Fees</h2>
       <p>UPI payments carry ₹0 convenience fee. Card and NetBanking convenience fees (plus applicable GST) are displayed transparently before checkout.</p>`
    );
  }

  function supportHandler(_req, res) {
    const email = compliance().supportEmail || "g.amaresh18@gmail.com";
    sendHtml(
      res,
      "FinMoney Support & Account Deletion",
      `<p>Need help with a bill payment, wallet load, Lent &amp; Borrow record, or your FinMoney account?</p>
       <h2>Support Contact</h2>
       <p>Email: <a href="mailto:${email}">${email}</a></p>
       <h2>How to Delete Your Account</h2>
       <ol>
         <li>Open <strong>FinMoney</strong> on Android or iOS.</li>
         <li>Go to <strong>Profile &amp; Settings</strong>.</li>
         <li>Tap <strong>Delete Account &amp; Cloud Data</strong> and confirm deletion.</li>
       </ol>
       <p>Deleting your account removes your Firebase authentication profile, Firestore user documents, and local device records. If you no longer have app access, email us from your registered address.</p>`
    );
  }

  return { privacyHandler, termsHandler, supportHandler };
}
