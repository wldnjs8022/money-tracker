# REST API

The Spring Boot backend (`backend/`) serves JSON under `/api`. The React frontend (`frontend/`) calls it with
Axios; in development Vite proxies `/api` to `http://localhost:8080`, so the browser sees one origin.
Response and request shapes are typed in `frontend/src/api/types.ts`.

## Conventions

- **Auth:** an HttpOnly cookie `mt_session` holds a JWT (HS256, 30 days). The server re-issues it on a GET
  when it is more than a day old, so an active user stays signed in. Guests get the same kind of token. The
  token carries the user's session version (`users.session_version`): signing out, or a guest becoming a
  member, bumps it, and every token issued before stops working. A token that doesn't work leaves its cookie
  in place until the next sign-in replaces it: answers arrive in any order, and one that cleared the cookie
  could undo a sign-in another tab just made.
- **CSRF:** every non-GET request (on any path) must send `X-Requested-With: XMLHttpRequest` (the Axios
  instance does); without it the server answers 403. Cross-site pages can't add that header without a CORS
  preflight, which the server never approves, and the cookie is `SameSite=Lax`.
- **Rate limits** (`RateLimitFilter`, fixed windows in memory): per client address, `login` 5 a minute,
  `signup` 5 a minute and 30 a day, `guest` 10 a minute and 50 a day; `ai/parse` 20 a minute and 300 a day,
  both per address and per user, counted only for signed-in requests, plus one budget for the whole server
  (`AI_DAILY_LIMIT`, 500 a day; 0 allows none). Only requests that pass the CSRF check are counted, and a request refused
  by one window counts toward none. An IPv6 client counts by its /64. Past a limit: 429 with `Retry-After`
  (seconds) and a sentence that says roughly how long (or, for the server's AI budget, to type the line
  in). The address is the TCP peer. Behind a reverse proxy, `FORWARD_HEADERS=native` takes it from
  `X-Forwarded-For` instead, trusted only when the proxy connects from `TRUSTED_PROXIES`, comma-separated
  CIDR ranges (default: this machine, `127.0.0.0/8, ::1/128`; a server in a container sees a proxy on the
  host at its Docker network's gateway); the proxy must send that header. The server
  refuses to start with an entry that has no `/prefix` (Tomcat would read the value as a regular
  expression) or with `FORWARD_HEADERS=framework` (it trusts the header from anyone). `RATE_LIMIT=false`
  turns off the per-address and per-user limits; the server's AI budget stays.
- **Errors:** a 4xx/5xx status with `{ "error": "한국어 문장" }`, ready to show as is. 400 invalid input,
  401 not signed in, 403 a non-GET request without `X-Requested-With`, 404 not found (or not yours),
  405 method not supported, 409 conflict, 422 the AI declined the line, 429 too many requests,
  502/503 AI problems, 500 anything unexpected. A request the server refuses before it reaches the API
  (a malformed path, say) answers in the server's own format.
- **Scope:** every endpoint except `/api/auth/*` works on the signed-in user's own data only.
  An id in the path that belongs to someone else answers 404, never 403 (403 only comes from the CSRF
  check). One in a body (`walletId`, `toWalletId`, `categoryId`) answers 400, as an unknown one does.
- **Overlapping writes:** one user's writes to the ledger run one at a time: each takes the user's row lock
  before it reads anything (`UserLock`). A PATCH changes only its own keys, so two with different keys both
  land; a PUT replaces the whole record, wallet or category, and the last one wins. Deleting a record twice
  answers 200 and 404. Writes that still collide (a deadlock, 10 seconds of waiting, two sign-ups with one
  email) answer 409 and change nothing.
- **Formats:** dates `YYYY-MM-DD` (Korea time) in the years 1900–2999, timestamps ISO-8601 UTC with
  microseconds, amounts whole won. A fraction, a quoted number or `""` where the API takes an integer (an
  amount, an opening balance) is a 400.
- **Bodies and queries:** JSON bodies only. A body is at most 65,536 characters, with strings up to 10,000
  characters, 1,000 tokens and 32 levels of nesting; anything bigger is a 400. The biggest real body, a
  category with 50 keywords, is about 2,000 characters and 65 tokens. A form body over 1 KB
  is refused before it is read, and any non-JSON body is a 400; multipart isn't parsed. A query with a
  malformed `%`-escape or more than 1000 parameters is a 400.
- **Defaults:** list and page endpoints (`/api/transactions`, `/api/inbox`, `/api/dashboard`) read their query
  the way the pages read a URL: an unknown `view`, `type` or `month` falls back to the default, and a
  malformed wallet or category id drops that filter, instead of a 400. `from`/`to` are the exception (see
  Transactions).
- Void operations answer `204 No Content`.

## Auth and guests

| Method | Path | Body | Answer |
| --- | --- | --- | --- |
| GET | `/api/auth/me` | | `CurrentUser`, or 401 |
| POST | `/api/auth/guest` | `{ guestId }` | `AuthResponse`. Finds the guest for this UUID or creates one (with the default wallets and categories). |
| POST | `/api/auth/signup` | `{ name?, email, password, guestId? }` | `AuthResponse`. With a guest (the signed-in guest or `guestId`), the guest becomes the account and keeps all its data; tokens issued to the guest stop working. 409 when the email is taken. |
| POST | `/api/auth/login` | `{ email, password, guestId? }` | `AuthResponse`. A guest's wallets, categories and records are merged into the account, then the guest is deleted. |
| POST | `/api/auth/logout` | | 204. Clears the cookie and ends the session on every device (every earlier token stops working). |

Emails are trimmed and lowercased, then compared exactly. Sign-up takes the browser's `type="email"` rule
(ASCII only) with a dot in the domain, at most 255 characters; a password is 8 characters to 72 UTF-8 bytes
(what BCrypt reads).

The browser keeps the guest UUID in `localStorage` (`mt.guestId`). It is the guest's only key: the server
stores just its SHA-256. After a sign-up or login that merged it, the frontend forgets the UUID.

Sign-up and login lock the guest's row, after the password check, until they commit; a login that merges
then locks the account's row too. A save the guest sends meanwhile from another tab lands before (and comes
along), or waits: after a sign-up it lands in the new account, after a login it finds the guest gone and
answers 401. When two of them use one guest at once, the first takes its data and the other goes on without
a guest.

Merge rules (login with a guest, `GuestMergeService`):
- A guest category with the same kind and name (ignoring case) as one of the account's maps onto it. Its
  keywords are added, except words the account already owns (ignoring case and spaces), up to 50 per
  category; the rest are dropped.
- Any other guest category moves over, without the keywords the account already owns.
- A guest wallet maps onto the account's first active (not archived) wallet of the same kind and name
  (ignoring case) when its opening balance is 0 or the same. Each account wallet takes at most one guest
  wallet, so a transfer between two guest wallets never vanishes.
- Every other guest wallet moves over, renamed "이름 (게스트)" (then "이름 (게스트 2)", ...) when an account
  wallet of any kind, archived included, or a wallet already moved over has that name.
- No record or opening balance is edited. A mapped guest wallet is taken to be the same wallet as the
  account's, so its opening balance (0, or the same as the account's) isn't counted a second time.
- Every record moves over with its review state, source line, creation and update times.

## Wallets (계좌)

| Method | Path | Body | Answer |
| --- | --- | --- | --- |
| GET | `/api/wallets?includeArchived=` | | `WalletWithBalance[]` (archived last, then sortOrder, createdAt). `includeArchived` defaults to `true`; `false` lists active wallets only. |
| POST | `/api/wallets` | `WalletInput` | `{ id }`. A missing or null `openingBalance` is 0. |
| PUT | `/api/wallets/{id}` | `WalletInput` | 204. A full edit: `openingBalance` is required ("시작 잔액을 입력해 주세요."). |
| DELETE | `/api/wallets/{id}` | | 204; 409 when the wallet has records ("보관해 주세요") |

## Categories (카테고리)

| Method | Path | Body | Answer |
| --- | --- | --- | --- |
| GET | `/api/categories` | | `CategoryRow[]` (active only, by kind, sortOrder) |
| GET | `/api/categories/usual?month=YYYY-MM` | | `{ [categoryId]: number }` |
| POST | `/api/categories` | `CategoryInput` | `{ id }`; 400 when a keyword belongs to another category (ignoring case and spaces, as the parser compares words) |
| PUT | `/api/categories/{id}` | `CategoryInput` | 204 (the kind can't change) |
| POST | `/api/categories/{id}/keywords` | `{ keyword }` | 204 (adding a word it already has is a no-op) |
| DELETE | `/api/categories/{id}` | | 204; its records become 미분류 |

## Transactions (기록)

| Method | Path | Body | Answer |
| --- | --- | --- | --- |
| GET | `/api/transactions?month=&view=&type=&walletId=&categoryId=&q=` | | `TransactionRow[]`. `month` defaults to this month. |
| GET | `/api/transactions?from=&to=&...` | | Same, for an inclusive date range instead of a month. Given either, both must be dates with `from` ≤ `to`, at most 3,700 days (400 otherwise, as `/api/stats`). |
| GET | `/api/inbox?view=&month=&type=&wallet=&category=&q=` | | `InboxData` for the 기록 page |
| GET | `/api/review-count` | | `{ count }` |
| POST | `/api/transactions` | `CreateTransactionInput` | `{ id }`. The server derives `reviewReason` from `origin`. |
| PUT | `/api/transactions/{id}` | `TransactionInput` | 204. A full edit; saving a pending record confirms it. |
| PATCH | `/api/transactions/{id}` | `{ patch: TransactionPatch, confirm?: boolean }` | 204. Only the keys present change (`null` clears). Picking a category or `confirm: true` confirms. |
| POST | `/api/transactions/{id}/confirm` | | 204 |
| POST | `/api/transactions/{id}/unconfirm` | | 204 |
| POST | `/api/transactions/{id}/duplicate` | | `{ id }` (dated today, never pending) |
| DELETE | `/api/transactions/{id}` | | `DeletedTransaction` |
| POST | `/api/transactions/restore` | `DeletedTransaction` | `{ id }`; 409 when it already came back; 400 when the snapshot isn't one (timestamps outside 1900–2999 included) |

List filters: `view=review` lists every pending record (any month, newest first) and ignores the month;
`view=transfer` lists the month's transfers. `type` is `income` or `expense`. `walletId` matches records from
or to that wallet. `categoryId=none` means uncategorized (transfers excluded). `q` matches the memo, the
category name or a tag; `#출장` keeps the records with that tag and not a longer one (leading `#` marks are
dropped, as they are from a saved tag). Both ignore case and accents. Rows are ordered by date, createdAt and
id, newest first.

Review reasons (`reviewReason`, see `ReviewRules.java` and `TransactionService.create`): transfers never need
review; no category → `uncategorized`; `origin=ai` → `ai`; a categorized `origin=quick` expense whose
placeKey (the memo's first word, lowercased, split on JS `\s`) equals no stored record's placeKey →
`new_place` (incomes never are). Keys compare exactly after lowercasing, so `café` and `cafe`, or `ＣＵ` and `cu`, are
different places. A record is pending while it has a reason and no `reviewedAt`.

## Overview and statistics

| Method | Path | Answer |
| --- | --- | --- |
| GET | `/api/entry-context` | `EntryContext` |
| GET | `/api/dashboard?month=YYYY-MM` | `Dashboard` (홈). `month` is optional; a missing, invalid or future month answers this month (see `month` in the answer). |
| GET | `/api/stats?from=YYYY-MM-DD&to=YYYY-MM-DD&unit=day\|week\|month` | `Stats` (통계). `to` is inclusive, at most 3,700 days. `unit` is optional: `day` up to 31 days, `week` up to 185, else `month`. |

Net worth is every wallet's opening balance plus income minus expense, up to that day in the statistics; the
홈 figure and wallet balances count records dated later too. Transfers move money between the user's own
wallets, so they never change it; a card's balance goes negative as it is spent.

## AI quick entry

| Method | Path | Body | Answer |
| --- | --- | --- | --- |
| POST | `/api/ai/parse` | `{ text }` | `AiParseResult` (the text is cut to 300 characters). 400 when the text is empty or there is no wallet, 422 when the model declines the line, 502 when the AI call fails or its answer can't be read, 503 when `ANTHROPIC_API_KEY` isn't set. |
