# Orbo Link protocol — v1

Shared by the **Orbo Link** Android app (`apps/link`, package `org.orbo.link`)
and the **orbo-link** desktop CLI (`tools/pc-link`). One direct byte-stream
connection between the user's PC (initiator, "PC") and the user's phone
(responder, "phone"). No server, relay, cloud, analytics or accounts exist
anywhere in this protocol.

- USB transport (phase 5a): phone listens on the Android abstract local
  socket `orbo_link_v1`; PC runs
  `adb forward tcp:127.0.0.1:<port> localabstract:orbo_link_v1` and connects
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
big-endian per-direction counter starting at 0, AAD = ASCII `orbo-link/v1`.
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
  values as standard Base64.
- `device_id` = lowercase hex of the first 8 bytes of
  `SHA-256("orbo-link/v1 device" ‖ identity_public)` (16 hex chars).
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

- Pairing label: `"orbo-link/v1 pair"`
- Session label: `"orbo-link/v1 session"`

HKDF is HKDF-SHA-256 (RFC 5869) with `salt = transcript` and
`IKM = E ‖ S` (64 bytes). HMAC is HMAC-SHA-256. All comparisons of proof
values are constant-time.

## 3. Handshake

All handshake frames are plaintext JSON objects with a `"t"` type field.
`v` is the protocol version (`1`); anything else is rejected.

Device names: 1..=64 characters after trimming; control characters are
stripped before sending and on receipt (for display only).

### 3.1 `hello` (PC → phone)

```json
{"t":"hello","v":1,"name":"<pc name>","id":"<b64 identity_pub>","eph":"<b64 ephemeral_pub>","nonce":"<b64 16 bytes>","pair":false}
```

`pair` is `true` only for the `orbo-link pair` command.

### 3.2 Response when `pair` is `false`

- If the PC identity is in the phone's pairings, the phone replies with its
  own `hello` (same fields, `pair` absent/false; phone's `id`, fresh `eph`,
  `nonce`) and both sides enter a **session**:
  - Each side computes `E`, `S`, the session transcript and derives
    - `k_pc_to_phone = HKDF-Expand(PRK, "orbo-link/v1 key pc->phone", 32)`
    - `k_phone_to_pc = HKDF-Expand(PRK, "orbo-link/v1 key phone->pc", 32)`
  - The PC verifies the phone's `id` equals the paired phone key and uses
    the stored phone identity key for `S`; the phone uses the stored PC
    identity key for `S`.
  - Both sides immediately send one encrypted frame
    `{"t":"ready","v":1}` and require the peer's first encrypted frame to be
    exactly that. Any other first frame, or a decryption failure, closes the
    connection.
- Otherwise the phone replies `{"t":"error","code":"not_paired","message":"Run orbo-link pair on the PC."}`
  and closes. (An unpaired PC never triggers a pairing prompt on the phone.)

### 3.3 Pairing when `pair` is `true`

1. Phone sends `pair_challenge`:

   ```json
   {"t":"pair_challenge","v":1,"name":"<phone name>","id":"<b64 identity_pub>","eph":"<b64 ephemeral_pub>","nonce":"<b64 16 bytes>"}
   ```

   If the PC identity is already paired on the phone, the phone starts the
   same flow again (re-pairing replaces the existing record after approval).

2. Both sides compute (independently, from the same transcript):

   - `prk = HKDF-Extract(salt = pairing transcript, IKM = E ‖ S)`
   - `pair_key = HKDF-Expand(prk, "orbo-link/v1 pair-key", 32)`
   - 6-digit short authentication code:
     `n = u32_be(SHA-256("orbo-link/v1 sas" ‖ transcript)[0..4]) mod 1_000_000`,
     shown zero-padded as `XXX XXX` (digits `XXXXXX`).
   - `pc_proof = HMAC-SHA-256(pair_key, "pc-confirm")`
   - `phone_proof = HMAC-SHA-256(pair_key, "phone-approve")`

3. The phone screen shows "Pairing request from <pc name>", the code
   `XXX XXX`, and Approve / Reject. The PC prints its own computed code and
   asks the user to type the code shown on the phone.

4. PC user types a code. Spaces are ignored. If it does not equal the PC's
   own computed code the PC sends `{"t":"pair_reject"}` and closes (this is
   what stops a machine-in-the-middle, whose two transcripts would produce
   different codes).

5. PC sends `{"t":"pair_proof","proof":"<b64 pc_proof>"}`.

6. Phone verifies `pc_proof` (constant-time). On mismatch, or if the user
   tapped Reject, the phone sends `{"t":"pair_reject"}` (or `error`) and
   closes without storing anything. On ok, and once the user has tapped
   Approve, the phone sends `{"t":"pair_confirm","proof":"<b64 phone_proof>"}`
   and waits up to 10 s for `pair_finish`.

7. PC verifies `phone_proof`. On mismatch it closes and stores nothing. On
   ok it stores the phone pairing (phone identity public key, name, date),
   sends `{"t":"pair_finish"}`, closes, and reports success.

8. Phone stores the PC pairing (PC identity public key, name, date) only
   after receiving `pair_finish`. Timeouts: pairing prompt is cancelled
   after 120 s without user action; a closed connection cancels it.

A pairing record stores only: peer identity public key (32 bytes), peer
display name, and the date added. The static Diffie-Hellman secret `S` is
recomputed from the stored public key on each connection; no other secret
is stored.

Errors during the handshake use `{"t":"error","code":"...","message":"..."}`
with codes such as `bad_message`, `unsupported_version`, `not_paired`,
`unknown_peer`, `pair_rejected`, `bad_proof`, `timeout`.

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
- Handshake timeout 15 s per read (pairing prompt up to 120 s on the phone).
- Suggested receive idle timeout: 1800 s (CLI `--timeout`).
- Phone: listener exists only while the Orbo Link screen is open and the
  PC Link switch is on. PC: state is kept only under its state directory.

## 7. Test vectors

Known-answer tests live next to the code (RFC 7748, RFC 5869, RFC 8439, and
SHA-256 vectors in `tools/pc-link/src/crypto.rs`; cross-language framing and
transcript checks in `apps/link` JVM tests). The two implementations must
agree on every vector.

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
  authenticate each other (pairing) or prove possession of the paired keys
  (session), so an on-path attacker can only drop connections, not read or
  alter them.
- **Discovery.** The phone registers an Android NSD (DNS-SD / mDNS) service
  while the TCP listener is up, and unregisters it when the listener stops:
  - service type `_orbolink._tcp.` (domain `local.`)
  - instance name `Orbo Link <phone name>`, sanitised like a device name
    and capped at 63 UTF-8 bytes (one DNS label, never splitting a code
    point)
  - port: the actual TCP listener port
  - TXT: `v=1` (protocol version) and `id=<device_id>` (the phone's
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
