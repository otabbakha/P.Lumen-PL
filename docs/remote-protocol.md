# Remote control protocol – functional specification

This document describes, in plain words, how the Stellantis remote-control service behaves as seen from a client. It is the only input for the implementation in `app/src/main/java/app/plumen/remote/`. It contains interface facts (addresses, field names, numeric constants, algorithms) that any compatible client must use; it deliberately contains no source code.

## 1. Overview

Remote commands (climate, charging, wake-up) are sent over MQTT. The MQTT password is a short-lived *remote access token*. A remote access token is obtained either

- with a *refresh token* from a previous token response (free), or
- with a *one-time code* (OTP) generated on the phone by a software authenticator of the inWebo type.

The authenticator must be enrolled once per phone with an SMS code and the user's 4-digit app PIN. Stellantis allows roughly **6 one-time codes per day per account**; the client must count them and refuse to generate more.

## 2. Enrolment (once)

1. Ask the REST API for the customer number (`StellantisApi.customerId()`), store it.
2. Ask the REST API to send an SMS code to the account's phone (`StellantisApi.requestSmsCode()`).
3. The user enters the SMS code (4–12 alphanumerics) and the PIN (exactly 4 digits).
4. Create a new authenticator state:
   - `deviceId`: 8 random bytes as lowercase hex
   - `alea`: 16 random bytes as lowercase hex
   - `serial` = deviceId + `/_/` + alea
   - `kma` = first 32 hex characters of SHA-256-hex of (PIN + `;` + serial). Interpreted as 16 raw bytes it is an AES-128 key (call it the *local key*).
   - initial values: `id` = empty, `lastsync` = `0`, `K0` = empty, `K1` = empty, `s_id` = `[]`.
5. Run the activation exchange (section 3.3). On success store the state, encrypted, on the device.
6. Immediately obtain the first remote access token (section 4) so the user sees right away whether everything works.

Resetting remote control deletes the authenticator state, the cached tokens and any "rejected" marker, and closes MQTT.

## 3. inWebo authenticator

### 3.1 Transport

- Endpoint: `https://otp.mpsa.com/iwws/MAC`
- Method: HTTP GET; all parameters are URL-encoded query parameters.
- User-Agent: `Dalvik/2.1.0 (Linux; U; Android 8.0.0; Android SDK built for x86_64 Build/OSR1.180418.004)`
- The answer is XML (an XML declaration may precede it). Its root element is named after the step: `ActionSetup` for a setup step, `ActionFinalize` for a finalize step; any other root is an error. Each direct child element is a key; its trimmed text is the value. If a key repeats, the first occurrence counts.
- Every answer has `err`; anything other than `OK` is a failure. Known values: `NOK:ACCESS` (SMS code or PIN wrong), `NOK:NOK_BLOCKED` (too many wrong PINs), `NOK:MAXNBTOOLS` and `NOK:FORBIDDEN` (too many registered devices or SMS activations; the user removes the registered smartphones in the brand's own app).

### 3.2 Common parameters and helpers

Every request carries: `mode` (`activate` or `otp`), `id` (current id), `lastsync` (current tsync value), `version` = `Generator-1.0/0.2.11`, `macid` = `bb8e981582b0f31353108fb020bead1c`. (Exception: the second activation finalize in 3.3 step 3 sends only the parameters listed there.)

*Responses* R0, R1, R2 for a challenge `ch` (may be empty), current `K0`, current `K1`:
- R0 = SHA-256-hex(`ch;K0;serial`)
- R1 = SHA-256-hex(`ch;K0;K1`)
- R2 = SHA-256-hex(`ch;K0;` + PIN) when the current *action* is `synchro`, otherwise SHA-256-hex(`ch;K0;`)

*Synchronising state* from an answer:
- `id` present and non-empty → becomes the new id
- `K0` present and non-empty → hex-decode, AES-128-ECB **decrypt** without padding using the local key, store as hex
- `K1` present and non-empty → same as K0
- `dK1` present and non-empty → new K1 = first 32 hex characters of SHA-256-hex(old K1 + `;` + dK1)
- `s_n` present and non-empty → tsync = value of `Tsync`

*Server RSA keys*: the server sends RSA moduli as hex strings (e.g. `Kfact`, `Kiw`, `ms_key`). The public exponent is always **17**.
- *Encrypt for the server*: RSA-OAEP with SHA-256 and MGF1-SHA-256, empty label, using the modulus and e = 17.
- *Open data from the server* ("decrypt with the public key"): split the hex-decoded data into 128-byte blocks. For each block compute c^17 mod n, left-pad to the modulus length k, and undo OAEP encoding (SHA-256, MGF1-SHA-256, empty label): first byte must be 0, masked seed is the next 32 bytes, masked DB the rest; seed = maskedSeed XOR MGF1(maskedDB, 32); DB = maskedDB XOR MGF1(seed, k-33); DB must start with SHA-256 of the empty string, followed by zero bytes, a 0x01 byte, then the message. Concatenate the hex of all messages.

### 3.3 Activation

1. Setup: `mode=activate`, `action=ActionSetup`, `code=<SMS>` (+ common parameters). Root must be `ActionSetup`, `err=OK`. Keep `Kfact` (a modulus). Open `Kiw` with `Kfact` → hex string, which is itself a modulus (call it Kiw). Clear the challenge.
2. Finalize: `mode=activate`, `action=ActionFinalize`, `lang=fr`, `ack=` (empty), `serial`, `code=<SMS>`, `Kma` = hex(encrypt-for-server(raw bytes of kma, Kiw)), `pin` = hex(encrypt-for-server(UTF-8 PIN, Kiw)), `name` = `Android SDK built for x86_64 / UNKNOWN`, plus R0, R1, R2 (current action empty). Root `ActionFinalize`, `err=OK`, then synchronise state.
   If `ms_n` is missing, empty or `0`, no secret is registered. P.Lumen always starts with an empty state, so it treats this as a failed activation: codes made without the secret would all be refused.
3. An `ms_n` above 1 is not supported: treat the activation as failed. Otherwise a secret must be registered: take `challenge` from the answer; set the stored action to `synchro` (it stays so for later code generation); open `ms_key` with `Kfact` → modulus M. Create 16 random bytes RB. Store `secVal` = hex(AES-128-ECB encrypt RB with the local key) and `s_id` from the answer. Send: `action=ActionFinalize`, `mode=ms`, `ms_id0` = answer's `ms_id`, `ms_val0` = hex(encrypt-for-server(RB, M)), `macid`, `id`, `lastsync`, `ms_n=1`, plus R0, R1, R2 computed with action `synchro`. Synchronise state from the answer. Clear the challenge.

### 3.4 Generating a one-time code

Repeat at most twice:
1. Setup: `mode=otp`, `action=ActionSetup`, `sid=<s_id>`. `err` must be `OK`; store `challenge`.
2. Finalize: `mode=otp`, `action=ActionFinalize`, `lang=fr`, `ack=`, `keytype=0`, `sid=<s_id>`, plus R0, R1, R2 with the stored action. `err` must be `OK`. Synchronise state, store `defi` and `format`.
3. If the answer has no element `J`, stop repeating. A `J` after the second round means that there is no usable code: use none, but keep the state and count the try.

`defi` is a signed 32-bit integer; missing, empty, unreadable or out of range counts as 0. It goes into the code as a plain number without leading zeros. The secret that goes into the code depends on it:
- `defi` above 0: `secVal` decrypted with the local key (the random bytes RB of the activation), as 32 lowercase hex characters.
- `defi` 0 or below: `secVal` as stored, i.e. encrypted.

The code: H = SHA-256 of the UTF-8 string `K1:defi:secret`. Let A = big-endian unsigned 32-bit value of H[0..3] AND 0x0FFFFFFF, B = big-endian unsigned 32-bit value of H[4..7] AND 1023. N = A × 1024 + B. The server names the format:
- `8LC`: N in base 36 with the alphabet `abcdefghijklmnopqrstuvwxyz0123456789`, **least significant digit first**, always 8 characters: shorter ones are filled with `a` (zero) at the end. About 28 % of the codes need this.
- `8C`: the lowest 23 bits of N in decimal, filled with leading zeros to 8 digits.
- Missing: treated as `8LC`. Any other format: use no code.

The answer to Finalize may also carry `ms_n` above 0, which offers a new secret to register (as in 3.3, step 3) before the code is made. `ms_key` is then opened with the last `Kfact` seen in any Setup answer, so `Kfact` is kept with the state. P.Lumen only notes this for the problem report.

Not confirmed with the real server yet (22 December 2026): the rules for `defi` above 0, the length and the format. Other open projects always use the encrypted `secVal` and do not fill up short codes.

After each code, persist the updated state and increase the daily counter (counter resets on a new local date).

Errors from the authenticator mean the enrolment is no longer valid: mark remote control as *rejected* (stored marker) so the UI asks for a new set-up.

## 4. Remote access token

- Obtain via `StellantisApi.remoteAccessToken(body)` where body is JSON:
  - with refresh token: `{"grant_type":"refresh_token","refresh_token":"…"}`
  - with a one-time code: `{"grant_type":"password","password":"<code>"}`
- Success: HTTP OK and `access_token` present. Also read `expires_in` (seconds, default 3600) and `refresh_token` (may be missing).
- Cache: access token valid until now + expires_in − 120 s. A refresh token is valid for about 3 days; treat it as valid until now + 3 days − 1 hour from when it was issued. Keep the old refresh token if a response carries none.
- Other clients have seen the refresh token refused about 24 hours after it was issued. So it is used every 8 hours in the background, which also gives a new one; this never uses a one-time code.
- Order: cached access token → refresh token → new one-time code (counts against the daily limit; refuse when 6 codes were used today).
- Refresh token answered with 429/502/503/504 → try again later. Any other failure → use a one-time code, at most once in 30 minutes, and for commands the app sends by itself only while 2 codes stay left. HTTP 400/401/403 also means that the refresh token is dead: forget it.
- HTTP 401 concerns the sign-in of the account (the bearer token of the request): renew that and send the same request once more before treating it as a refusal.
- One-time code answered with HTTP 400/401/403 → mark remote control as *rejected*. Any other failure → use no further code for 30 minutes. These times are stored, because background jobs often run in a new process.
- `invalid_grant` for a fresh one-time code has been reported by users of other clients too, some of whom succeeded with a later try. The cause is not known.
- After getting a new access token, an existing MQTT connection must be closed (its password is outdated).

## 5. MQTT

- Broker: `ssl://mwa.mpsa.com:8885`, MQTT 3.1.1, clean session, keep-alive 120 s, connect timeout 20 s.
- Connection check after the set-up: connect and subscribe only. Nothing is published, so the car is not involved. It costs one one-time code for the first remote access.
- Client id: send an empty one, so the broker assigns an id (allowed in MQTT 3.1.1 with a clean session). When the broker answers the connection with code 2 (identifier rejected), try once more at once with a random id of 22 letters and digits. Observed on 22 December 2026: an id made of a fixed prefix and 20 hex characters was refused with code 2.
- Checked on 22 December 2026: with an empty client id the CONNECT packet is identical, byte for byte, to that of the Python MQTT library other clients use.
- Username: `IMA_OAUTH_ACCESS_TOKEN`; password: the remote access token.
- Subscribe (QoS 0) to `psa/RemoteServices/to/cid/<customer>/#`.
- Publish (QoS 0) a request to `psa/RemoteServices/from/cid/<customer>` + the command's service path.
- Service paths: climate on/off → `/ThermalPrecond`; charge start/stop → `/VehCharge`; wake-up → `/VehCharge/state`; set climate programs → `/ThermalPrecond`; horn → `/Horn`; lights → `/Lights`; lock/unlock → `/Doors`.

Request JSON:
- `access_token`: the remote access token
- `customer_id`: customer number
- `correlation_id`: 32 lowercase hex characters (random UUID without dashes) followed by the UTC time as `yyyyMMddHHmmssSSS`
- `req_date`: UTC time as `yyyy-MM-dd'T'HH:mm:ss'Z'`
- `vin`: vehicle VIN
- `req_parameters`: per command:
  - climate: `asap` = `activate` or `deactivate`, and `programs` = the vehicle's current preconditioning programs (`VehicleStatus.programsJson`). The programs must always be sent; if unknown, send four empty programs: `program1`…`program4`, each `{"day":[0,0,0,0,0,0,0],"hour":34,"minute":7,"on":0}`. Otherwise the vehicle deletes its programs.
  - charging: `program` = `{"hour":H,"minute":M}` from the vehicle's next delayed charging time (ISO duration like `PT22H30M` in `VehicleStatus.nextDelayedTime`; hour defaults to 23 and minute to 0 if unknown) and `type` = `immediate` to start, `delayed` to stop.
  - wake-up: `{"action":"state"}`
  - set climate programs: same shape as climate, with the new `programs` and `asap` = `activate` if the vehicle is preconditioning right now, otherwise `deactivate` (so the running state does not change).
  - horn: `{"nb_horn":2,"action":"activate"}`
  - lights: `{"duration":10,"action":"activate"}` (seconds)
  - lock / unlock: `{"action":"lock"}` / `{"action":"unlock"}`

Not every vehicle supports horn, lights or remote locking. The app shows lock/unlock only when the status reports a lock state (`doorsState.lockedState`), and hides horn, lights or lock for a vehicle once it answers such a command with `300` (refused), or with `400` and the reason below.

Answers arrive on the subscribed topic as JSON with `correlation_id` and `return_code` (or `process_code`). Codes `900` (accepted), `901` (waking the vehicle), `902` (checking) and `903` (passed on to the vehicle) are interim: keep waiting. `0` = success. `400` = not authorised. With a `reason` that contains `no.matching.service.key`, the car's connected services do not include this function: do not retry, the access is fine (other clients read it the same way). Otherwise the token may be outdated: get a fresh token (forced, skipping the cache) and retry once, unless the current one was issued less than 2 minutes ago. If it happens again, only this command was refused. It says nothing about the set-up, so do not mark *rejected*; that is decided only when asking for a token. Observed on 24 December 2026: a car without the horn and lights service answered `/Lights` with `400` twice, seconds after a connection check with a new token had worked. Other known codes: `300` refused, `500` vehicle error, `113` unknown vehicle. A `300` whose `reason` says that the request timed out, or that comes a minute or more after an interim code, means that the vehicle did not answer; it does not mean that the function is missing.

Wait at most 60 s for the first answer ("no answer" otherwise) and 150 s after each interim code, 240 s in all: the final answer can come two minutes after the last step. Commands the app sends by itself wait 75 s in all. If only interim codes came, the outcome is unknown: look at the vehicle's status before reporting anything, and never call it refused.

If connecting or sending fails, drop the connection and retry once. If the connection is lost after sending, do not send again (the car may have got the command): report "no answer". The broker closes the connection without any MQTT answer when it does not take the access token, even one that should still be valid. So the retry uses a new access token (forced, skipping the cache), unless the current one was issued for this command or less than 2 minutes ago.

Assumption, not proven: the broker seems to drop full-size TCP packets, which is why other clients ask for smaller ones; ask for a smaller maximum segment size where the platform allows it.

## 6. State shown to the app

- *Blocked* reasons in this order: not logged in; rejected marker present; authenticator state or customer number missing (not set up); otherwise ready.
- Count of one-time codes used today.
- Commands are serialized (one at a time).
