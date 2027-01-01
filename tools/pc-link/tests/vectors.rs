//! Deterministic protocol test vectors shared with the Android test suite
//! (`apps/link/src/test/kotlin/org/orbo/link/link/LinkVectorsTest.kt`).
//!
//! Every secret below is a fixed test value; none of these keys are used
//! outside tests.

use orbo_link::crypto::*;
use orbo_link::proto::*;

const PC_STATIC: [u8; 32] = [
    0x10, 0x11, 0x12, 0x13, 0x14, 0x15, 0x16, 0x17, 0x18, 0x19, 0x1a, 0x1b, 0x1c, 0x1d, 0x1e, 0x1f, 0x20,
    0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28, 0x29, 0x2a, 0x2b, 0x2c, 0x2d, 0x2e, 0x2f,
];
const PC_EPH: [u8; 32] = [
    0x30, 0x31, 0x32, 0x33, 0x34, 0x35, 0x36, 0x37, 0x38, 0x39, 0x3a, 0x3b, 0x3c, 0x3d, 0x3e, 0x3f, 0x40,
    0x41, 0x42, 0x43, 0x44, 0x45, 0x46, 0x47, 0x48, 0x49, 0x4a, 0x4b, 0x4c, 0x4d, 0x4e, 0x4f,
];
const PH_STATIC: [u8; 32] = [
    0x50, 0x51, 0x52, 0x53, 0x54, 0x55, 0x56, 0x57, 0x58, 0x59, 0x5a, 0x5b, 0x5c, 0x5d, 0x5e, 0x5f, 0x60,
    0x61, 0x62, 0x63, 0x64, 0x65, 0x66, 0x67, 0x68, 0x69, 0x6a, 0x6b, 0x6c, 0x6d, 0x6e, 0x6f,
];
const PH_EPH: [u8; 32] = [
    0x70, 0x71, 0x72, 0x73, 0x74, 0x75, 0x76, 0x77, 0x78, 0x79, 0x7a, 0x7b, 0x7c, 0x7d, 0x7e, 0x7f, 0x80,
    0x81, 0x82, 0x83, 0x84, 0x85, 0x86, 0x87, 0x88, 0x89, 0x8a, 0x8b, 0x8c, 0x8d, 0x8e, 0x8f,
];
const PC_NONCE: [u8; 16] = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16];
const PH_NONCE: [u8; 16] = [16, 15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1];

struct Vectors {
    pc_id: String,
    ph_id: String,
    pc_eph_b64: String,
    ph_eph_b64: String,
    pc_nonce_b64: String,
    ph_nonce_b64: String,
    commit: String,
    sas: String,
    pair_key: String,
    pc_proof: String,
    phone_proof: String,
    pc_to_phone: String,
    phone_to_pc: String,
    ready_frame: String,
}

fn build() -> Vectors {
    let pc_static = Identity::from_secret(PC_STATIC);
    let pc_eph = Identity::from_secret(PC_EPH);
    let ph_static = Identity::from_secret(PH_STATIC);
    let ph_eph = Identity::from_secret(PH_EPH);
    let pc = HelloInfo { name: "Test PC".into(), id: pc_static.public_bytes(), eph: pc_eph.public_bytes(), nonce: PC_NONCE };
    let ph = HelloInfo { name: "Test Phone".into(), id: ph_static.public_bytes(), eph: ph_eph.public_bytes(), nonce: PH_NONCE };

    let k_pc = compute_pairing(Role::Pc, &pc_static, &pc_eph, &pc, &ph).unwrap();
    let k_ph = compute_pairing(Role::Phone, &ph_static, &ph_eph, &pc, &ph).unwrap();
    assert_eq!(k_pc.sas, k_ph.sas);
    assert_eq!(k_pc.pair_key, k_ph.pair_key);

    let s_pc = compute_session(Role::Pc, &pc_static, &pc_eph, &pc, &ph).unwrap();
    let s_ph = compute_session(Role::Phone, &ph_static, &ph_eph, &pc, &ph).unwrap();
    assert_eq!(s_pc.send_key, s_ph.recv_key);
    assert_eq!(s_pc.recv_key, s_ph.send_key);

    let mut tx = SecureStream::new(Vec::<u8>::new(), s_pc.clone());
    tx.send_json(&ControlMsg::Ready { v: PROTOCOL_VERSION }).unwrap();
    let wire = tx.into_inner();
    // The receiver must be able to open what the sender produced.
    let mut rx = SecureStream::new(std::io::Cursor::new(wire.clone()), s_ph.clone());
    match rx.recv().unwrap() {
        SecureFrame::Json(ControlMsg::Ready { v }) => assert_eq!(v, PROTOCOL_VERSION),
        _ => panic!("expected ready"),
    }

    Vectors {
        pc_id: pc_static.device_id(),
        ph_id: ph_static.device_id(),
        pc_eph_b64: b64(&pc.eph),
        ph_eph_b64: b64(&ph.eph),
        pc_nonce_b64: b64(&pc.nonce),
        ph_nonce_b64: b64(&ph.nonce),
        commit: hex_lower(&commit_to(&pc.id, &pc.eph, &pc.nonce)),
        sas: k_pc.sas.clone(),
        pair_key: hex_lower(&k_pc.pair_key),
        pc_proof: hex_lower(&pc_proof(&k_pc.pair_key)),
        phone_proof: hex_lower(&phone_proof(&k_pc.pair_key)),
        pc_to_phone: hex_lower(&s_pc.send_key),
        phone_to_pc: hex_lower(&s_pc.recv_key),
        ready_frame: hex_lower(&wire),
    }
}

#[test]
fn print_vectors() {
    let v = build();
    println!("pc_id={}", v.pc_id);
    println!("ph_id={}", v.ph_id);
    println!("pc_eph_b64={}", v.pc_eph_b64);
    println!("ph_eph_b64={}", v.ph_eph_b64);
    println!("pc_nonce_b64={}", v.pc_nonce_b64);
    println!("ph_nonce_b64={}", v.ph_nonce_b64);
    println!("commit={}", v.commit);
    println!("sas={}", v.sas);
    println!("pair_key={}", v.pair_key);
    println!("pc_proof={}", v.pc_proof);
    println!("phone_proof={}", v.phone_proof);
    println!("pc_to_phone={}", v.pc_to_phone);
    println!("phone_to_pc={}", v.phone_to_pc);
    println!("ready_frame={}", v.ready_frame);
}

#[test]
fn vectors_are_stable() {
    // Filled from the Rust implementation and mirrored in the Kotlin test;
    // any accidental change to the transcript, labels, HKDF info or framing
    // breaks interoperability and fails here first.
    let v = build();
    assert_eq!(v.pc_id, "7bc568f9ca814131");
    assert_eq!(v.ph_id, "e03f2c0a1af61569");
    assert_eq!(v.pc_eph_b64, "NOQtSvXvlKB6OoQgG4idTNGnQ8snsRtqEEOKj+uOWEc=");
    assert_eq!(v.ph_eph_b64, "I7e7jJGuAIcR+xKEZ4C83x4GX4Ib3+xJ9X58fc1MSCM=");
    assert_eq!(v.pc_nonce_b64, "AQIDBAUGBwgJCgsMDQ4PEA==");
    assert_eq!(v.ph_nonce_b64, "EA8ODQwLCgkIBwYFBAMCAQ==");
    // SHA-256("orbo-link/v2 commit" ‖ pc.id ‖ pc.eph ‖ pc.nonce)
    assert_eq!(v.commit, "7558c1bac3e1d21ccf8c2cd29fd1103399346d3a984f2855397b32bcb8df210e");
    assert_eq!(v.sas, "517 996");
    assert_eq!(v.pair_key, "0e084da80503153705173d0236d4e8a13f42b2dd55517b3c62c42b82c29fe1e3");
    assert_eq!(v.pc_proof, "208cd5cc4b313364b5a7109061257247277cc6b8c6d5f36cd019fc3f255e9174");
    assert_eq!(v.phone_proof, "dbcb64419cda3e5c044591fc0fb42d27dbef9f740aa780b67bcc0a2b7950b306");
    assert_eq!(v.pc_to_phone, "61b90af936449e1d1e362407d7a7d5902e80e0037e4d0ec19697208e7ce5608b");
    assert_eq!(v.phone_to_pc, "2d63d000fd1f88807517b8d0a81d445dcca4c309ae383aedda622fbf3265952b");
    // 4-byte length + 1 kind byte + 19-byte {"t":"ready","v":2} + 16-byte tag, hex encoded.
    assert_eq!(
        v.ready_frame,
        "000000249e5f8abc8e45c1f5e0bf5e2678028f169c981a1a058e73daf523a9e7fec0aac6107b3912"
    );
    assert_eq!(v.ready_frame.len(), 2 * (4 + 1 + 19 + 16));
}
