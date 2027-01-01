# Orbo Link protocol — v2

Shared by the **Orbo Link** Android app (`apps/link`, package `org.orbo.link`)
and the **orbo-link** desktop CLI (`tools/pc-link`). One direct byte-stream
connection between the user's PC (initiator, "PC") and the user's phone
(responder, "phone"). No server, relay, cloud, analytics or accounts exist
anywhere in this protocol.

Protocol version 2 replaces the v1 pairing handshake with a
commit-then-reveal exchange (section 3.3). Version 1 is rejected with
`unsupported_version`; the two versions do not interoperate.

- USB transport (phase 5a): phone listens on the Android abstract local
  socket `orbo_link_v2`; PC runs
  `adb forward tcp:127.0.0.1:<port> localabstract:orbo_link_v2` and connects
  to that loopback port.
- LAN transport (phase 5b): the same byte stream over TCP on the user's own
  network (section 8). Nothing in the protocol below depends on the
  transport.

## 1. Framing

Every frame is `u32` big-endian length `L` followed by `L` bytes.

| Limit | Value |
| :--- | :--- |
| Handshake frame payload | 1 ..= 8 192 bytes, UTF-8 JSON |
| Secure frame payload | 1 ..= 131 072 bytes (ciphertext, includes 16-byte tag) |
| Secure plaintext | 1 ..= 131 056 bytes |
| File chunk plaintext | 1 ..= 65 536 bytes |

After the handshake every frame is ChaCha20-Poly1305 ciphertext
(RFC 8439): key = direction key (32 bytes), nonce = 4 zero bytes ‖ 8-byte
big-endian per-direction counter starting at 0, AAD = ASCII `orbo-link/v2`.
A direction's counter increments once per frame and must never repeat or
wrap (a connection is closed long before 2^64 frames).

The decrypted plaintext starts with a 1-byte kind:

- `0x01` — UTF-8 JSON control message (§4).
- `0x02` — file chunk bytes belonging to the sender's active outgoing
  transfer (§5).

## 2. Keys and identities

- X25519 (RFC 7748) for everything. Each device has a long-term **identity**
  keypair, generated locally on first use. A connection adds **ephemeral**
  keypairs generated fresh for that connection.
- Public keys and nonces travel as standard Base64 (with padding); proof
  values and commitments as standard Base64.
- `device_id` = lowercase hex of the first 8 bytes of
  `SHA-256("orbo-link/v2 device" ‖ identity_public)` (16 hex chars).
  It is only a display/lookup label; keys are compared, not ids.
- Shared secrets are rejected if X25519 returns the all-zero value
  (low-order peer key).
- `S = X25519(my_static_private, peer_static_public)` (same on both sides).
- `E = X25519(my_ephemeral_private, peer_ephemeral_public)` (same on both sides).

Fixed-length transcript (all fields raw bytes, fixed order):

```
transcript = label ‖ pc_identity_pub(32) ‖ phone_identity_pub(32)
             ‖ pc_ephemeral_pub(32) ‖ phone_ephemeral_pub(32)
             ‖ pc_nonce(16) ‖ phone_nonce(16)
```

- Pairing label: `"orbo-link/v2 pair"`
- Session label: `"orbo-link/v2 session"`

HKDF is HKDF-SHA-256 (RFC 5869) with `salt = transcript` and
`IKM = E ‖ S` (64 bytes). HMAC is HMAC-SHA-256. All comparisons of proof
values and commitments are constant-time.

Pairing commitment:

```
commit = SHA-256("orbo-link/v2 commit" ‖ pc_identity_pub(32)
                 ‖ pc_ephemeral_pub(32) ‖ pc_nonce(16))
```

## 3. Handshake

All handshake frames are plaintext JSON objects with a `"t"` type field.
`v` is the protocol version (`2`); anything else (including `1`) is
rejected with `{"t":"error","code":"unsupported_version",...}`.

Device names: 1..=64 characters after trimming; control characters are
stripped before sending and on receipt (for display only).

### 3.1 `hello` (PC → phone)

Session hello (`pair` absent or `false`):

```json
{"t":"hello","v":2,"name":"<pc name>","id":"<b64 identity_pub>","eph":"<b64 ephemeral_pub>","nonce":"<b64 16 bytes>","pair":false}
```

Pairing hello (`pair` is `true`): it carries **only** the commitment; the
PC's `id`, `eph` and `nonce` are not sent until `reveal`:

```json
{"t":"hello","v":2,"name":"<pc name>","commit":"<b64 32-byte commit>","pair":true}
```

A pairing hello with missing, malformed or extra revealed fields is handled
as a bad message; the phone only accepts the `commit` field from it.

### 3.2 Response when `pair` is `false`

- If the PC identity is in the phone's pairings, the phone replies with its
  own `hello` (same fields as the session hello above, `pair` false; phone's
  `id`, fresh `eph`, `nonce`) and both sides enter a **session**:
  - Each side computes `E`, `S`, the session transcript and derives
    - `k_pc_to_phone = HKDF-Expand(PRK, "orbo-link/v2 key pc->phone", 32)`
    - `k_phone_to_pc = HKDF-Expand(PRK, "orbo-link/v2 key phone->pc", 32)`
  - The PC verifies the phone's `id` equals the paired phone key and uses
    the stored phone identity key for `S`; the phone uses the stored PC
    identity key for `S`.
  - Both sides immediately send one encrypted frame
    `{"t":"ready","v":2}` and require the peer's first encrypted frame to be
    exactly that. Any other first frame, or a decryption failure, closes the
    connection.
- Otherwise the phone replies `{"t":"error","code":"not_paired","message":"Run orbo-link pair on the PC."}`
  and closes. (An unpaired PC never triggers a pairing prompt on the phone.)

### 3.3 Pairing when `pair` is `true` — commit then reveal

1. PC sends the pairing `hello` above: version `2`, its display name, and
   `commit = SHA-256("orbo-link/v2 commit" ‖ id ‖ eph ‖ nonce)`. It does not
   reveal `id`, `eph` or `nonce` yet.
2. Phone sends `pair_challenge` with fresh fields:

   ```json
   {"t":"pair_challenge","v":2,"name":"<phone name>","id":"<b64 identity_pub>","eph":"<b64 ephemeral_pub>","nonce":"<b64 16 bytes>"}
   ```

   If the PC identity is already paired on the phone, the phone starts the
   same flow again (re-pairing replaces the existing record after approval).
3. PC sends `reveal` with the fields it committed to:

   ```json
   {"t":"reveal","id":"<b64 identity_pub>","eph":"<b64 ephemeral_pub>","nonce":"<b64 16 bytes>"}
   ```

4. Phone decodes the fields, checks
   `commit == SHA-256("orbo-link/v2 commit" ‖ reveal.id ‖ reveal.eph ‖ reveal.nonce)`
   in constant time, and builds the PC's `HelloInfo` from the hello's name
   and the revealed fields.
   - On mismatch the phone sends
     `{"t":"error","code":"bad_commit","message":"pairing commit did not match"}`
     and closes without sending `pair_ready` or showing any code.
   - On match the phone sends `{"t":"pair_ready"}`.
5. Both sides now compute (independently, from the same transcript):

   - `prk = HKDF-Extract(salt = pairing transcript, IKM = E ‖ S)`
   - `pair_key = HKDF-Expand(prk, "orbo-link/v2 pair-key", 32)`
   - 6-digit short authentication code:
     `n = u32_be(SHA-256("orbo-link/v2 sas" ‖ transcript)[0..4]) mod 1_000_000`,
     shown zero-padded as `XXX XXX` (digits `XXXXXX`).
   - `pc_proof = HMAC-SHA-256(pair_key, "pc-confirm")`
   - `phone_proof = HMAC-SHA-256(pair_key, "phone-approve")`

   The phone screen shows "Pairing request from <pc name>", the code
   `XXX XXX`, and Approve / Reject only after it has sent `pair_ready`. The
   PC prints its own computed code and asks the user to type the code shown
   on the phone.

6. PC user types a code. Spaces are ignored. If it does not equal the PC's
   own computed code the PC sends `{"t":"pair_reject"}` and closes.
7. PC sends `{"t":"pair_proof","proof":"<b64 pc_proof>"}`.
8. Phone verifies `pc_proof` (constant-time). On mismatch, or if the user
   tapped Reject, the phone sends `{"t":"pair_reject"}` (or `error`) and
   closes without storing anything. On ok, and once the user has tapped
   Approve, the phone sends `{"t":"pair_confirm","proof":"<b64 phone_proof>"}`
   and waits up to 10 s for `pair_finish`.
9. PC verifies `phone_proof`. On mismatch it closes and stores nothing. On
   ok it stores the phone pairing (phone identity public key, name, date),
   sends `{"t":"pair_finish"}`, closes, and reports success.
10. Phone stores the PC pairing (PC identity public key, name, date) only
    after receiving `pair_finish`. Timeouts: the reveal must arrive within
    15 s of `pair_challenge`; the phone waits up to 130 s for `pair_proof`
    and cancels the prompt after 120 s without user action; `pair_finish`
    must arrive within 10 s; a closed connection cancels the prompt.

**Why commit then reveal:** in v1 the PC revealed its identity key,
ephemeral key and nonce in the first message, so an active
machine-in-the-middle could grind its own handshake fields (about 2^20 tries
for the 6-digit code) until the code shown on the phone matched the code the
PC computed, then pair both sides under its own keys. In v2 the PC's fields
are fixed by `commit` before the phone chooses its fresh `pair_challenge`, and
the phone reveals its fields before the PC reveals. Neither side (nor a
man-in-the-middle) can choose or grind fields after seeing the other side's
fresh contribution; if the bytes on the two legs differ, the two 6-digit
codes differ except with negligible probability, and the PC's typed-code
check or the phone user's comparison rejects the pairing. The `pair_ready`
step guarantees the phone has accepted the commitment before the PC asks its
user for a code. `bad_commit` also rejects a PC that tries to reveal
different fields than it committed to.

A pairing record stores only: peer identity public key (32 bytes), peer
display name, and the date added. The static Diffie-Hellman secret `S` is
recomputed from the stored public key on each connection; no other secret
is stored.

Errors during the handshake use `{"t":"error","code":"...","message":"..."}`
with codes such as `bad_message`, `unsupported_version`, `not_paired`,
`unknown_peer`, `pair_rejected`, `bad_proof`, `bad_commit`, `timeout`.

## 4. Control messages (after `ready`)

Encrypted JSON frames (kind `0x01`). Unknown `t` values or malformed JSON
are protocol errors (`bad_message`) and close the connection. Unknown extra
fields are ignored.

| Message | Direction | Fields | Reply |
| :--- | :--- | :--- | :--- |
| `ping` | both | `n` (u32) | `pong` with same `n` |
| `pong` | both | `n` | — |
| `info` | PC → phone | — | `info_ok` |
| `info_ok` | phone → PC | `name`, `platform` (`"android"`), `app` (`"Orbo Link"`), `version` | — |
| `text` | PC → phone | `text` (UTF-8, ≤ 65 536 bytes) | `text_ok` or `error` |
| `text_ok` | phone → PC | — | — |
| `file_offer` | both | `id` (16 lowercase hex), `name`, `size` (u64), `sha256` (64 lowercase hex or `null`) | `file_accept` or `file_reject` |
| `file_accept` | receiver → sender | `id` | chunks, then `file_end` |
| `file_reject` | receiver → sender | `id`, `reason` | — |
| `file_end` | sender → receiver | `id` | `file_done` or `file_error` |
| `file_done` | receiver → sender | `id`, `sha256` (64 lowercase hex of received bytes) | — |
| `file_error` | receiver → sender | `id`, `reason` | — |
| `bye` | both | — | close |
| `error` | both | `code`, `message` | close |

- `text` is stored by the phone in its inbox as a text or link (a link is
  text starting with `http://` or `https://` after trimming). The phone does
  not open, fetch, or preview links.
- File `name`: 1..=200 characters; the receiver keeps only the final path
  component (both `/` and `\` are separators), strips control characters,
  rejects empty, `.` and `..`, and never overwrites an existing file.
- File `size`: 0 ..= 209 715 200 bytes (200 MiB).
- Only one outgoing and one incoming transfer may be active at a time per
  connection. A second offer while one is active is answered with
  `file_reject` reason `busy`; an offer id that is already active is rejected.
- Chunks (kind `0x02`) sent by a side always belong to that side's active
  outgoing transfer. A chunk with no active transfer is a protocol error.
  The total chunk bytes must equal `size`; more or fewer is an error, and
  the sender must send `file_end` only after all `size` bytes. Empty chunk
  frames are a protocol error.

## 5. File transfer sequence

```
sender                                              receiver
  file_offer {id,name,size,sha256?}  ------------>  validate offer
                                     <------------  file_accept {id} | file_reject {id,reason}
  chunk (kind 0x02) x N              ------------>
  file_end {id}                      ------------>
                                     <------------  file_done {id, sha256} | file_error {id, reason}
```

- The receiver accepts only from a paired peer over an authenticated
  session (every session is paired).
- The receiver writes chunks to a temporary file in its own inbox/cache.
  On `file_end` it checks the received byte count equals `size` and, when
  `sha256` was not `null`, that the SHA-256 equals the offered value. On
  success it atomically renames the temp file to its final sanitised,
  non-clashing name and replies `file_done` with the computed SHA-256.
  On any failure it deletes the temp file and replies `file_error` with
  `size_mismatch`, `hash_mismatch`, `bad_name`, `too_large`, `busy`,
  `write_failed` or `io_error`.
- Senders must not send the next chunk burst faster than the transport
  accepts it (ordinary blocking writes); receivers process frames
  sequentially.

## 6. Close and limits

- A connection is one session; there is no rekey or resume. Closing the
  transport (or sending `bye`) ends it. Each CLI command opens a fresh
  connection and handshake.
- Handshake timeout 15 s per read (pairing reveal 15 s and `pair_finish`
  10 s on the phone; pairing proof/prompt up to 120 s).
- Suggested receive idle timeout: 1800 s (CLI `--timeout`).
- Phone: listener exists only while the Orbo Link screen is open and the
  PC Link switch is on. PC: state is kept only under its state directory.
  Incoming connections are capped and pairing requests are rate-limited; a
  new pairing prompt replaces (cancels) an older pending one.

## 7. Test vectors

Known-answer tests live next to the code (RFC 7748, RFC 5869, RFC 8439, and
SHA-256 vectors in `tools/pc-link/src/crypto.rs`; cross-language framing,
commitment, transcript, proof and `ready` frame checks in
`tools/pc-link/tests/vectors.rs` and
`apps/link/src/test/kotlin/org/orbo/link/link/LinkVectorsTest.kt`). The two
implementations must agree on every vector (including the v2 `commit` and
`ready` frame).

## 8. LAN transport (phase 5b)

Transport only: the framing, handshake, pairing and encrypted session above
are byte-for-byte identical to USB. A connection arrives on exactly one
transport and that transport ends the connection when the phone stops
listening or the network path drops.

- **Socket.** While the link is on, the phone also listens on TCP port
  `47821` on all interfaces (IPv4 + IPv6). If that port cannot be bound the
  phone falls back to an ephemeral port and advertises the real one. The
  listener has no TLS and no application data before the handshake; every
  byte after the handshake is ChaCha20-Poly1305 encrypted and both sides
  authenticate each other (pairing with the commit-reveal code check) or
  prove possession of the paired keys (session), so an on-path attacker can
  only drop connections, not read or alter them.
- **Discovery.** The phone registers an Android NSD (DNS-SD / mDNS) service
  while the TCP listener is up, and unregisters it when the listener stops:
  - service type `_orbolink._tcp.` (domain `local.`)
  - instance name `Orbo Link <phone name>`, sanitised like a device name
    and capped at 63 UTF-8 bytes (one DNS label, never splitting a code
    point)
  - port: the actual TCP listener port
  - TXT: `v=2` (protocol version) and `id=<device_id>` (the phone's
    16-hex-character device id, so a PC can recognise a phone it paired
    over USB)
  - The host target and A/AAAA records are whatever Android NSD emits.
- **Desktop discovery.** `orbo-link discover [--timeout S]` and `--lan`
  browse with a small built-in mDNS client (no external service or daemon).
  Per RFC 6762 the browser binds UDP port 5353 with address reuse (the port
  is shared with other local mDNS software such as adb or browsers), joins
  `224.0.0.251` on every active IPv4 interface, and sends a standard PTR
  query for `_orbolink._tcp.local` out of each of those interfaces from
  source port 5353, repeating it every 700 ms for the timeout (default
  3 s). Android's NSD responder ignores queries from other source ports
  and answers queries from 5353 with multicast response packets carrying
  PTR, SRV, TXT and A/AAAA records, which the browser collects from the
  group socket. If UDP 5353 cannot be bound at all it falls back to an
  ephemeral port; answers then have to be unicast, which some responders
  (including Android's) do not send, so discovery can come back empty.
  The parser follows compression pointers, ignores other services and
  queries, prefers a non-loopback IPv4 address, then non-link-local IPv6;
  nothing outside the local network is contacted.
- **Transport selection (CLI).** USB via `adb forward` is the default.
  `--lan` uses discovery and connects to the first / matching phone;
  `--endpoint host:port` dials a TCP address directly (advanced: a phone
  whose address is shown or typed, or a test forward). All commands (`pair`,
  `status`, `push`, `send`, `receive`, `peers`, `unpair`) accept the same
  selection flags; `peers` and `unpair` never connect.
- **Android permission.** `INTERNET` is declared by the app solely because
  Android gates every TCP socket (and NSD) behind it. It is used only for
  the direct link to the paired PC on the user's own network: LAN/USB peer
  link only; no external endpoints, no relay, no analytics. If
  NSD registration fails (for example multicast is blocked on the network)
  the phone still listens on TCP and logs a warning; USB is unaffected.
- **Lifecycle.** Same as USB: both listeners and the NSD registration exist
  only while the Orbo Link screen is visible (or its system file picker is
  open) and the PC Link switch is on. There is no background service and
  no discovery/advertising outside that window.
