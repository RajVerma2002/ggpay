# GGPAY – Spring Boot website

Java 21 · Spring Boot 3 · Thymeleaf · H2 database

## Run

```
mvnw spring-boot:run          (Windows: mvnw.cmd spring-boot:run)
```

Open http://localhost:8080 — login for the admin and all partners: http://localhost:8080/login

Set the admin password before starting (otherwise a temporary one is printed in the console):

```
set GGPAY_ADMIN_PASSWORD=your-strong-password      (PowerShell: $env:GGPAY_ADMIN_PASSWORD="...")
```

Build a single runnable file: `mvnw package` → `java -jar target/ggpay-1.0.0.jar`

## Where things are

| What | File |
|---|---|
| Brand, phone, email, address, hours | `src/main/resources/application.properties` |
| Page content | `src/main/resources/templates/pages/*.html` |
| Header, menu, footer, sidebar | `src/main/resources/templates/fragments/layout.html` |
| Service list (footer / sidebar) | `src/main/java/com/ggpay/site/ServiceCatalog.java` |
| Form handling & validation | `src/main/java/com/ggpay/request/` |
| Partners, roles & login | `src/main/java/com/ggpay/member/`, `templates/login.html` |
| Wallet | `src/main/java/com/ggpay/wallet/` |
| Dashboard pages | `src/main/java/com/ggpay/dashboard/`, `templates/dashboard/`, `static/assets/css/dashboard.css` |
| Website requests (admin) | `src/main/java/com/ggpay/admin/`, `templates/admin/` |
| Bill payment (Eko BBPS) | `src/main/java/com/ggpay/bbps/`, `static/assets/js/bbps.js`, `templates/admin/bbps.html` |
| CSS, JS, images | `src/main/resources/static/assets/` |

## Partner network

```
Admin > Master Distributor > Distributor > Retailer > customer
```

- Every master distributor has one district with its own code (GJ001 = first district used in Gujarat). The distributors and retailers below belong to the same district. The codes are made by this app; they are not government codes.
- Open a partner to see the level below, the payments, the wallet and the profile. The search box finds partners by name, mobile, member ID, town, PIN code or district code.
- Each level creates the members directly below it and sends them balance. The retailer uses the balance to pay customers' bills.
- The admin logs in with `admin` and `GGPAY_ADMIN_PASSWORD`. Partners log in with their mobile number or member ID. A new partner gets a temporary password and must change it at the first login.
- Partners see only their own network. Levels above a retailer see the payments, but not the customer's name and mobile.
- Every balance change is one line in the wallet statement. A failed payment goes back to the retailer by itself. While a result is not known, the amount stays on hold.
- The balance is only a number in this app. Keep at least the same amount in the Eko wallet, because that is what really pays the bills.

## Login code by email (Brevo)

With a Brevo API key set, a login needs the password **and** a 6-digit code sent to the member's email from `verify@ggpay.co.in`. Without a key, the password alone logs in.

| Variable | Value |
|---|---|
| `BREVO_API_KEY` | API key from Brevo (SMTP & API > API keys) |
| `GGPAY_ADMIN_EMAIL` | Where the admin's code goes, default `support@ggpay.co.in` |
| `GGPAY_MAIL_FROM` | Sender, default `verify@ggpay.co.in` |

- In Brevo, verify the domain `ggpay.co.in` (or the sender address). Brevo refuses mail from an unverified sender.
- On your own computer, put the values in `config/application.properties` (that folder is not sent to GitHub). On Render, set them as environment variables.
- A code works for 10 minutes and only once. A new one can be asked after a minute. Five wrong passwords or codes lock the login for 15 minutes.
- Every member needs an email. Members created before this change get one with **Edit details**.

## Bill payment (Eko BBPS)

- **Retailer:** Dashboard > Pay a bill. Gets the bill, collects the money and pays from the retailer's wallet.
- **Website visitor:** Recharge & Bills > Bills. Sends a request; the admin collects the money and pays it under Bill requests.
- If a result is **Pending**, never pay again. Press **Check status**.

It is switched off (the simple request form is shown) until these environment variables are set:

| Variable | Value |
|---|---|
| `EKO_DEVELOPER_KEY`, `EKO_ACCESS_KEY` | Keys from the Eko console. Public test keys: https://eps.eko.in/llms.txt |
| `EKO_INITIATOR_ID` | Mobile number registered with Eko |
| `EKO_USER_CODE` | Eko retailer/agent code |
| `EKO_BASE_URL` | Leave empty for the test server. Live: `https://api.eko.in/ekoicici/v3` |

Never put the keys in a file that goes to GitHub.

Before going live:

- Complete Eko's KYC and get BBPS (service code 53) activated. Every retailer needs an own Eko user code: enter it on the retailer's page as admin. Without it the retailer cannot pay real bills.
- Host the app and its database in India. Eko's partner agreement requires it, and Eko may also ask for your server's fixed IP.
- Use a permanent database. On hosts that clear files on restart, the H2 file and all payment records are lost.
- Show the Bharat BillPay logo as NPCI's branding rules require (ask Eko for the files).
- Test each important biller with a small real bill. The test server returns the same sample bill for every biller.

Submitted forms are stored in `./data/ggpay.mv.db` (created on first run).
