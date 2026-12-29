//! Orbo Link desktop library.
//!
//! Shared protocol implementation for the `orbo-link` CLI. The full wire
//! specification is `docs/PC_LINK_PROTOCOL.md`; the Android app
//! (`apps/link`) implements the same protocol independently.

pub mod crypto;
pub mod frame;
pub mod proto;
