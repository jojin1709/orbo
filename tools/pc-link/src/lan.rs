//! LAN transport discovery: a tiny mDNS (DNS-SD) browser for `_orbolink._tcp.local`.
//!
//! The phone advertises its TCP listener with Android NSD (mDNS). Following RFC
//! 6762, the browse query is sent to the link-local multicast group
//! `224.0.0.251:5353` **from UDP source port 5353**, and responders multicast
//! their answers back to that group and port. Android's responder in particular
//! ignores queries sent from other source ports, so the browser opens UDP 5353
//! with address reuse (normal for mDNS: adb, browsers and printers share it),
//! joins the group on every active IPv4 interface, and sends the query out of
//! each of them. If port 5353 cannot be bound at all it falls back to an
//! ephemeral port, which only standards-compliant unicast responders answer.
//! Only the user's local network is involved; nothing here contacts an external
//! host.
//!
//! The parser only understands the few DNS record types DNS-SD uses (PTR, SRV,
//! TXT, A, AAAA) and ignores everything else.

use crate::ops::OpError;
use std::collections::HashMap;
use std::net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr, SocketAddrV4};
use std::time::{Duration, Instant};

/// DNS-SD service type used by Orbo Link (must match the Android app).
pub const SERVICE_NAME: &str = "_orbolink._tcp.local";
/// Default TCP port of the Orbo Link LAN listener (must match `LinkLimits.LAN_PORT`).
pub const LAN_TCP_PORT: u16 = 47821;
/// mDNS link-local multicast group and port.
pub const MDNS_GROUP: Ipv4Addr = Ipv4Addr::new(224, 0, 0, 251);
pub const MDNS_PORT: u16 = 5353;

const RR_A: u16 = 1;
const RR_PTR: u16 = 12;
const RR_TXT: u16 = 16;
const RR_AAAA: u16 = 28;
const RR_SRV: u16 = 33;

/// One Orbo Link phone found on the local network.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct DiscoveredPhone {
    /// Service instance name shown to the user (e.g. "Orbo Link Pixel 7").
    pub name: String,
    /// Device id from the TXT record (`id=`), when present.
    pub id: Option<String>,
    /// Reachable address and TCP port.
    pub addr: SocketAddr,
}

/// Builds the DNS query for a PTR lookup of `_orbolink._tcp.local`.
pub fn build_query() -> Vec<u8> {
    let mut out = Vec::with_capacity(48);
    // ID 0, flags 0 (standard query), QDCOUNT 1, other counts 0.
    out.extend_from_slice(&[0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0]);
    for label in ["_orbolink", "_tcp", "local"] {
        out.push(label.len() as u8);
        out.extend_from_slice(label.as_bytes());
    }
    out.push(0);
    out.extend_from_slice(&RR_PTR.to_be_bytes());
    out.extend_from_slice(&1u16.to_be_bytes()); // IN
    out
}

/// Parses a DNS name starting at `*offset`, following compression pointers.
/// Advances `*offset` past the name (or the pointer) in the original position.
fn read_name(packet: &[u8], offset: &mut usize) -> Option<Vec<String>> {
    let mut labels: Vec<String> = Vec::new();
    let mut pos = *offset;
    let mut next_off: Option<usize> = None;
    let mut jumps = 0usize;
    loop {
        let len = *packet.get(pos)?;
        if len == 0 {
            if next_off.is_none() {
                next_off = Some(pos + 1);
            }
            break;
        }
        if len & 0xC0 == 0xC0 {
            let lo = *packet.get(pos + 1)?;
            let ptr = (((len & 0x3F) as usize) << 8) | lo as usize;
            if next_off.is_none() {
                next_off = Some(pos + 2);
            }
            jumps += 1;
            if jumps > 32 || ptr >= packet.len() {
                return None;
            }
            pos = ptr;
            continue;
        }
        if len & 0xC0 != 0 {
            return None; // reserved label type
        }
        let len = len as usize;
        if len > 63 || pos + 1 + len > packet.len() || labels.len() >= 128 {
            return None;
        }
        let label = std::str::from_utf8(&packet[pos + 1..pos + 1 + len]).ok()?;
        labels.push(label.to_string());
        pos += 1 + len;
    }
    *offset = next_off?;
    Some(labels)
}

/// Lowercase dotted form used as a map key.
fn canonical(labels: &[String]) -> String {
    labels.iter().map(|l| l.to_ascii_lowercase()).collect::<Vec<_>>().join(".")
}

/// Splits `<instance>._orbolink._tcp.local` into the instance labels, if it
/// belongs to the Orbo Link service.
fn instance_part(labels: &[String]) -> Option<&[String]> {
    let n = labels.len();
    if n < 4 {
        return None;
    }
    let is = |i: usize, want: &str| labels[n - i].eq_ignore_ascii_case(want);
    if is(3, "_orbolink") && is(2, "_tcp") && is(1, "local") {
        Some(&labels[..n - 3])
    } else {
        None
    }
}

/// What we learned from mDNS response packets so far.
#[derive(Default, Debug)]
pub struct MdnsCollector {
    ptrs: Vec<String>,
    display: HashMap<String, String>,
    srv: HashMap<String, (String, u16)>,
    addrs: HashMap<String, Vec<IpAddr>>,
    ids: HashMap<String, String>,
}

impl MdnsCollector {
    pub fn new() -> Self {
        Self::default()
    }

    /// True when no complete phone (service + address) has been seen yet.
    pub fn is_empty(&self) -> bool {
        self.phones().is_empty()
    }

    fn instances(&self) -> Vec<String> {
        let mut out: Vec<String> = Vec::new();
        for p in &self.ptrs {
            if !out.contains(p) {
                out.push(p.clone());
            }
        }
        for key in self.srv.keys() {
            let labels: Vec<String> = key.split('.').map(|s| s.to_string()).collect();
            if instance_part(&labels).is_some() && !out.contains(key) {
                out.push(key.clone());
            }
        }
        out
    }

    /// Resolves everything seen into phones with a reachable address.
    pub fn phones(&self) -> Vec<DiscoveredPhone> {
        let mut out = Vec::new();
        for instance in self.instances() {
            let Some((target, port)) = self.srv.get(&instance) else {
                continue;
            };
            let Some(addr) = pick_addr(self.addrs.get(target).map(|v| v.as_slice()).unwrap_or(&[])) else {
                continue;
            };
            let name = self
                .display
                .get(&instance)
                .cloned()
                .unwrap_or_else(|| instance.clone());
            let id = self.ids.get(&instance).cloned();
            out.push(DiscoveredPhone {
                name,
                id,
                addr: SocketAddr::new(addr, *port),
            });
        }
        out.sort_by(|a, b| a.name.to_lowercase().cmp(&b.name.to_lowercase()).then(a.addr.cmp(&b.addr)));
        out.dedup_by(|a, b| a.name == b.name && a.addr == b.addr);
        out
    }

    /// Consumes the collector and returns the resolved phones.
    pub fn into_phones(self) -> Vec<DiscoveredPhone> {
        self.phones()
    }

    /// Feeds one received packet into the collector. Returns true when the
    /// packet was a well-formed DNS response (even if it held nothing useful).
    pub fn feed(&mut self, packet: &[u8]) -> bool {
        if packet.len() < 12 {
            return false;
        }
        let flags = u16::from_be_bytes([packet[2], packet[3]]);
        if flags & 0x8000 == 0 || (flags >> 11) & 0xF != 0 {
            return false; // not a standard response
        }
        let qd = u16::from_be_bytes([packet[4], packet[5]]) as usize;
        let an = u16::from_be_bytes([packet[6], packet[7]]) as usize;
        let ns = u16::from_be_bytes([packet[8], packet[9]]) as usize;
        let ar = u16::from_be_bytes([packet[10], packet[11]]) as usize;
        let mut off = 12usize;
        for _ in 0..qd {
            if read_name(packet, &mut off).is_none() || off + 4 > packet.len() {
                return false;
            }
            off += 4;
        }
        let total = an.saturating_add(ns).saturating_add(ar);
        let mut records = 0usize;
        for _ in 0..total {
            let ok = self.read_record(packet, &mut off);
            if !ok {
                return records > 0; // keep whatever parsed cleanly before a bad tail
            }
            records += 1;
        }
        true
    }

    fn read_record(&mut self, packet: &[u8], off: &mut usize) -> bool {
        let Some(owner_labels) = read_name(packet, off) else {
            return false;
        };
        if *off + 10 > packet.len() {
            return false;
        }
        let rtype = u16::from_be_bytes([packet[*off], packet[*off + 1]]);
        let rclass = u16::from_be_bytes([packet[*off + 2], packet[*off + 3]]) & 0x7FFF;
        let rdlen = u16::from_be_bytes([packet[*off + 8], packet[*off + 9]]) as usize;
        let rdata = *off + 10;
        let Some(rdata_end) = rdata.checked_add(rdlen) else {
            return false;
        };
        if rdata_end > packet.len() {
            return false;
        }
        *off = rdata_end;
        if rclass != 1 {
            return true; // only IN records are relevant
        }
        let owner = canonical(&owner_labels);
        match rtype {
            RR_PTR => {
                let mut p = rdata;
                if let Some(target_labels) = read_name(packet, &mut p) {
                    if owner == SERVICE_NAME {
                        if let Some(inst) = instance_part(&target_labels) {
                            let key = canonical(&target_labels);
                            let shown = inst.join(".");
                            if !self.ptrs.contains(&key) {
                                self.ptrs.push(key.clone());
                            }
                            self.display.entry(key).or_insert(shown);
                        }
                    }
                }
            }
            RR_SRV => {
                if rdlen >= 7 {
                    let port = u16::from_be_bytes([packet[rdata + 4], packet[rdata + 5]]);
                    let mut p = rdata + 6;
                    if let Some(target_labels) = read_name(packet, &mut p) {
                        if p <= rdata_end && port != 0 {
                            self.srv.insert(owner.clone(), (canonical(&target_labels), port));
                            // Remember the display name even if the PTR was missed.
                            if let Some(inst) = instance_part(&owner_labels) {
                                self.display.entry(owner.clone()).or_insert_with(|| inst.join("."));
                            }
                        }
                    }
                }
            }
            RR_TXT => {
                let mut p = rdata;
                while p < rdata_end {
                    let l = packet[p] as usize;
                    p += 1;
                    if p + l > rdata_end {
                        break;
                    }
                    if let Ok(text) = std::str::from_utf8(&packet[p..p + l]) {
                        if let Some((k, v)) = text.split_once('=') {
                            if k.eq_ignore_ascii_case("id") && !v.is_empty() && v.len() <= 64 {
                                self.ids.insert(owner.clone(), v.to_ascii_lowercase());
                            }
                        }
                    }
                    p += l;
                }
            }
            RR_A => {
                if rdlen == 4 {
                    let ip = IpAddr::V4(Ipv4Addr::new(packet[rdata], packet[rdata + 1], packet[rdata + 2], packet[rdata + 3]));
                    self.add_addr(owner, ip);
                }
            }
            RR_AAAA => {
                if rdlen == 16 {
                    let mut b = [0u8; 16];
                    b.copy_from_slice(&packet[rdata..rdata + 16]);
                    self.add_addr(owner, IpAddr::V6(Ipv6Addr::from(b)));
                }
            }
            _ => {}
        }
        true
    }

    fn add_addr(&mut self, host: String, ip: IpAddr) {
        let list = self.addrs.entry(host).or_default();
        if !list.contains(&ip) {
            list.push(ip);
        }
    }
}

/// Picks the best address to connect to: IPv4 first, then non-link-local IPv6.
fn pick_addr(addrs: &[IpAddr]) -> Option<IpAddr> {
    addrs
        .iter()
        .copied()
        .find(|ip| matches!(ip, IpAddr::V4(v4) if !v4.is_loopback() && !v4.is_link_local() && !v4.is_unspecified()))
        .or_else(|| {
            addrs.iter().copied().find(|ip| match ip {
                IpAddr::V6(v6) => {
                    let first = v6.segments()[0];
                    !v6.is_loopback() && !v6.is_unspecified() && (first & 0xffc0) != 0xfe80
                }
                _ => false,
            })
        })
}

/// Platform socket calls std does not expose: binding UDP 5353 with address
/// reuse before bind, joining the multicast group and choosing the outgoing
/// interface per send, plus listing the local IPv4 interface addresses.
#[cfg(windows)]
mod sys {
    use std::io;
    use std::net::{Ipv4Addr, UdpSocket};
    use std::os::windows::io::{AsRawSocket, FromRawSocket, RawSocket};
    use std::sync::Once;

    const INVALID_SOCKET: usize = !0usize;
    const AF_INET: i32 = 2;
    const SOCK_DGRAM: i32 = 2;
    const IPPROTO_UDP: i32 = 17;
    const SOL_SOCKET: i32 = 0xFFFF;
    const SO_REUSEADDR: i32 = 0x0004;
    const IPPROTO_IP: i32 = 0;
    const IP_ADD_MEMBERSHIP: i32 = 12;
    const IP_MULTICAST_IF: i32 = 9;
    const IP_MULTICAST_TTL: i32 = 10;

    #[repr(C)]
    struct InAddr {
        s_addr: [u8; 4],
    }

    #[repr(C)]
    struct SockAddrIn {
        sin_family: u16,
        sin_port: u16,
        sin_addr: InAddr,
        sin_zero: [u8; 8],
    }

    #[link(name = "ws2_32")]
    extern "system" {
        fn socket(af: i32, ty: i32, protocol: i32) -> usize;
        fn bind(s: usize, name: *const SockAddrIn, namelen: i32) -> i32;
        fn setsockopt(s: usize, level: i32, optname: i32, optval: *const u8, optlen: i32) -> i32;
        fn closesocket(s: usize) -> i32;
        fn WSAGetLastError() -> i32;
    }

    #[link(name = "iphlpapi")]
    extern "system" {
        fn GetIpAddrTable(table: *mut u8, size: *mut u32, order: i32) -> u32;
    }

    static WSA: Once = Once::new();

    fn ensure_wsa() {
        WSA.call_once(|| {
            // Creating a std socket runs WSAStartup for the process.
            let _ = UdpSocket::bind(("127.0.0.1", 0));
        });
    }

    fn last_error() -> io::Error {
        io::Error::from_raw_os_error(unsafe { WSAGetLastError() })
    }

    fn raw_setopt(sock: &UdpSocket, level: i32, name: i32, bytes: &[u8]) -> io::Result<()> {
        let rc = unsafe {
            setsockopt(
                sock.as_raw_socket() as usize,
                level,
                name,
                bytes.as_ptr(),
                bytes.len() as i32,
            )
        };
        if rc == 0 {
            Ok(())
        } else {
            Err(last_error())
        }
    }

    fn ip_mreq_bytes(multi: Ipv4Addr, iface: Ipv4Addr) -> [u8; 8] {
        let mut out = [0u8; 8];
        out[0..4].copy_from_slice(&multi.octets());
        out[4..8].copy_from_slice(&iface.octets());
        out
    }

    /// Binds 0.0.0.0:5353 when possible (shared with other mDNS software),
    /// otherwise falls back to an ephemeral port. Returns `(socket, on_5353)`.
    pub fn open_udp_bound() -> io::Result<(UdpSocket, bool)> {
        ensure_wsa();
        let handle = unsafe { socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP) };
        if handle == INVALID_SOCKET {
            return Err(last_error());
        }
        let on: i32 = 1;
        let ttl: i32 = 255;
        let reuse = unsafe { setsockopt(handle, SOL_SOCKET, SO_REUSEADDR, &on as *const i32 as *const u8, 4) };
        let _ = unsafe { setsockopt(handle, IPPROTO_IP, IP_MULTICAST_TTL, &ttl as *const i32 as *const u8, 4) };
        if reuse != 0 {
            let e = last_error();
            unsafe { closesocket(handle) };
            return Err(e);
        }
        let mut bound = false;
        let mut on_5353 = false;
        for (port, want_mdns) in [(super::MDNS_PORT, true), (0u16, false)] {
            let addr = SockAddrIn {
                sin_family: AF_INET as u16,
                sin_port: port.to_be(),
                sin_addr: InAddr { s_addr: [0; 4] },
                sin_zero: [0; 8],
            };
            if unsafe { bind(handle, &addr, std::mem::size_of::<SockAddrIn>() as i32) } == 0 {
                bound = true;
                on_5353 = want_mdns;
                break;
            }
        }
        if !bound {
            let e = last_error();
            unsafe { closesocket(handle) };
            return Err(e);
        }
        Ok((unsafe { UdpSocket::from_raw_socket(handle as RawSocket) }, on_5353))
    }

    pub fn join_group(sock: &UdpSocket, iface: Ipv4Addr) -> io::Result<()> {
        raw_setopt(sock, IPPROTO_IP, IP_ADD_MEMBERSHIP, &ip_mreq_bytes(super::MDNS_GROUP, iface))
    }

    pub fn set_multicast_if(sock: &UdpSocket, iface: Ipv4Addr) -> io::Result<()> {
        // On Windows IP_MULTICAST_IF takes an ip_mreq with imr_interface set.
        raw_setopt(sock, IPPROTO_IP, IP_MULTICAST_IF, &ip_mreq_bytes(Ipv4Addr::UNSPECIFIED, iface))
    }

    /// IPv4 addresses of all adapters, from GetIpAddrTable (iphlpapi).
    pub fn local_ipv4_ifaces() -> Vec<Ipv4Addr> {
        let mut size = 0u32;
        unsafe { GetIpAddrTable(std::ptr::null_mut(), &mut size, 0) };
        if size < 4 {
            return Vec::new();
        }
        let mut buf = vec![0u8; size as usize];
        let rc = unsafe { GetIpAddrTable(buf.as_mut_ptr(), &mut size, 0) };
        if rc != 0 {
            return Vec::new();
        }
        let count = u32::from_ne_bytes([buf[0], buf[1], buf[2], buf[3]]) as usize;
        let mut out = Vec::new();
        for i in 0..count {
            // MIB_IPADDRROW is 24 bytes: dwAddr (network order), dwIndex, dwMask, ...
            let off = 4 + i * 24;
            if off + 4 > buf.len() {
                break;
            }
            let ip = Ipv4Addr::new(buf[off], buf[off + 1], buf[off + 2], buf[off + 3]);
            if super::usable_ipv4(ip) && !out.contains(&ip) {
                out.push(ip);
            }
        }
        out
    }
}

#[cfg(unix)]
mod sys {
    use std::io;
    use std::mem::{size_of, zeroed};
    use std::net::{Ipv4Addr, UdpSocket};
    use std::os::unix::io::{AsRawFd, FromRawFd};
    use std::ptr;

    fn cvt(rc: i32) -> io::Result<()> {
        if rc == 0 {
            Ok(())
        } else {
            Err(io::Error::last_os_error())
        }
    }

    fn raw_setopt(sock: &UdpSocket, level: i32, name: i32, bytes: &[u8]) -> io::Result<()> {
        let rc = unsafe {
            libc::setsockopt(
                sock.as_raw_fd(),
                level,
                name,
                bytes.as_ptr() as *const libc::c_void,
                bytes.len() as libc::socklen_t,
            )
        };
        cvt(rc)
    }

    pub fn open_udp_bound() -> io::Result<(UdpSocket, bool)> {
        let fd = unsafe { libc::socket(libc::AF_INET, libc::SOCK_DGRAM, libc::IPPROTO_UDP) };
        if fd < 0 {
            return Err(io::Error::last_os_error());
        }
        let on: libc::c_int = 1;
        let on_bytes = unsafe { std::slice::from_raw_parts(&on as *const _ as *const u8, size_of::<libc::c_int>()) };
        let _ = raw_setopt_fd(fd, libc::SOL_SOCKET, libc::SO_REUSEADDR, on_bytes);
        // BSD/macOS need SO_REUSEPORT to share a bound UDP port; best effort.
        #[cfg(any(target_os = "macos", target_os = "freebsd", target_os = "openbsd", target_os = "netbsd", target_os = "dragonfly"))]
        {
            let _ = raw_setopt_fd(fd, libc::SOL_SOCKET, libc::SO_REUSEPORT, on_bytes);
        }
        let ttl: u8 = 255;
        let _ = raw_setopt_fd(fd, libc::IPPROTO_IP, libc::IP_MULTICAST_TTL, std::slice::from_ref(&ttl));

        let mut bound = false;
        let mut on_5353 = false;
        for (port, want_mdns) in [(super::MDNS_PORT, true), (0u16, false)] {
            let mut addr: libc::sockaddr_in = unsafe { zeroed() };
            addr.sin_family = libc::AF_INET as _;
            addr.sin_port = port.to_be();
            addr.sin_addr = libc::in_addr { s_addr: 0 };
            let rc = unsafe {
                libc::bind(
                    fd,
                    &addr as *const libc::sockaddr_in as *const libc::sockaddr,
                    size_of::<libc::sockaddr_in>() as libc::socklen_t,
                )
            };
            if rc == 0 {
                bound = true;
                on_5353 = want_mdns;
                break;
            }
        }
        if !bound {
            let e = io::Error::last_os_error();
            unsafe { libc::close(fd) };
            return Err(e);
        }
        Ok((unsafe { UdpSocket::from_raw_fd(fd) }, on_5353))
    }

    fn raw_setopt_fd(fd: i32, level: i32, name: i32, bytes: &[u8]) -> io::Result<()> {
        let rc = unsafe {
            libc::setsockopt(
                fd,
                level,
                name,
                bytes.as_ptr() as *const libc::c_void,
                bytes.len() as libc::socklen_t,
            )
        };
        cvt(rc)
    }

    fn in_addr_bytes(ip: Ipv4Addr) -> [u8; 4] {
        // s_addr holds the address in network byte order (the four octets).
        ip.octets()
    }

    pub fn join_group(sock: &UdpSocket, iface: Ipv4Addr) -> io::Result<()> {
        let mut bytes = [0u8; 8];
        bytes[0..4].copy_from_slice(&in_addr_bytes(super::MDNS_GROUP));
        bytes[4..8].copy_from_slice(&in_addr_bytes(iface));
        raw_setopt(sock, libc::IPPROTO_IP, libc::IP_ADD_MEMBERSHIP, &bytes)
    }

    pub fn set_multicast_if(sock: &UdpSocket, iface: Ipv4Addr) -> io::Result<()> {
        raw_setopt(sock, libc::IPPROTO_IP, libc::IP_MULTICAST_IF, &in_addr_bytes(iface))
    }

    /// IPv4 addresses of the up interfaces, from getifaddrs.
    pub fn local_ipv4_ifaces() -> Vec<Ipv4Addr> {
        let mut out = Vec::new();
        let mut head: *mut libc::ifaddrs = ptr::null_mut();
        if unsafe { libc::getifaddrs(&mut head) } != 0 {
            return out;
        }
        let mut cur = head;
        while !cur.is_null() {
            let ifa = unsafe { &*cur };
            cur = ifa.ifa_next;
            if ifa.ifa_addr.is_null() || (ifa.ifa_flags & libc::IFF_UP as u32) == 0 {
                continue;
            }
            let sa = unsafe { &*ifa.ifa_addr };
            if sa.sa_family as i32 != libc::AF_INET {
                continue;
            }
            let sin = unsafe { &*(ifa.ifa_addr as *const libc::sockaddr_in) };
            let ip = Ipv4Addr::from(sin.sin_addr.s_addr.to_ne_bytes());
            if super::usable_ipv4(ip) && !out.contains(&ip) {
                out.push(ip);
            }
        }
        unsafe { libc::freeifaddrs(head) };
        out
    }
}

/// Addresses worth trying for LAN multicast: real unicast IPv4 addresses of
/// active interfaces (no loopback, link-local, multicast or broadcast).
fn usable_ipv4(ip: Ipv4Addr) -> bool {
    !ip.is_loopback() && !ip.is_link_local() && !ip.is_unspecified() && !ip.is_multicast() && !ip.is_broadcast()
}

/// Sends a PTR query for `_orbolink._tcp.local` from UDP port 5353 on every
/// active IPv4 interface (resending every 700 ms) and collects the multicast
/// answers for up to `timeout`.
pub fn browse(timeout: Duration) -> Result<Vec<DiscoveredPhone>, OpError> {
    let timeout = timeout.max(Duration::from_millis(200));
    let (socket, _on_mdns_port) = sys::open_udp_bound().map_err(|e| {
        OpError::Msg(format!(
            "could not open a local UDP socket for LAN discovery: {e}. Check that Wi-Fi/Ethernet is connected, or pass --endpoint host:port."
        ))
    })?;

    // Join the group on each local interface, so answers arriving on any of
    // them are delivered to this socket. If no interface can be listed or
    // joined, fall back to the OS default interface.
    let ifaces = sys::local_ipv4_ifaces();
    let mut joined: Vec<Ipv4Addr> = Vec::new();
    for ip in &ifaces {
        if sys::join_group(&socket, *ip).is_ok() {
            joined.push(*ip);
        }
    }
    if joined.is_empty() && sys::join_group(&socket, Ipv4Addr::UNSPECIFIED).is_ok() {
        joined.push(Ipv4Addr::UNSPECIFIED);
    }

    let group = SocketAddr::V4(SocketAddrV4::new(MDNS_GROUP, MDNS_PORT));
    let query = build_query();
    let send_queries = || -> bool {
        let mut sent = false;
        // With no joined interface at all, try once with the OS default route.
        let targets: Vec<Ipv4Addr> = if joined.is_empty() { vec![Ipv4Addr::UNSPECIFIED] } else { joined.clone() };
        for ip in targets {
            if !ip.is_unspecified() && sys::set_multicast_if(&socket, ip).is_err() {
                continue;
            }
            if socket.send_to(&query, group).is_ok() {
                sent = true;
            }
        }
        sent
    };

    let first_sent = send_queries();
    if !first_sent && ifaces.is_empty() {
        return Err(OpError::Msg(format!(
            "could not send the LAN discovery query to {MDNS_GROUP}:{MDNS_PORT}. Check that Wi-Fi/Ethernet is connected, or pass --endpoint host:port."
        )));
    }

    let start = Instant::now();
    let deadline = start + timeout;
    let mut next_send = start + Duration::from_millis(700);
    let mut collector = MdnsCollector::new();
    let mut buf = [0u8; 9000];
    loop {
        let now = Instant::now();
        if now >= deadline {
            break;
        }
        if now >= next_send {
            let _ = send_queries(); // retry in case a UDP datagram was lost
            next_send = now + Duration::from_millis(700);
        }
        let until_send = next_send.saturating_duration_since(now);
        let wait = (deadline - now).min(until_send).min(Duration::from_millis(200)).max(Duration::from_millis(10));
        if socket.set_read_timeout(Some(wait)).is_err() {
            break;
        }
        match socket.recv_from(&mut buf) {
            Ok((n, _src)) => {
                collector.feed(&buf[..n]);
            }
            Err(e) if e.kind() == std::io::ErrorKind::WouldBlock || e.kind() == std::io::ErrorKind::TimedOut => {}
            Err(_) => {
                // Transient receive error (e.g. ICMP port unreachable on Windows); keep listening.
            }
        }
    }
    Ok(collector.into_phones())
}

#[cfg(test)]
mod tests {
    use super::*;

    struct DnsBuilder {
        buf: Vec<u8>,
        counts: [u16; 4],
    }

    impl DnsBuilder {
        fn new_response() -> Self {
            DnsBuilder {
                buf: vec![0, 0, 0x84, 0x00, 0, 0, 0, 0, 0, 0, 0, 0],
                counts: [0, 0, 0, 0],
            }
        }

        fn name(&mut self, labels: &[&str]) {
            for l in labels {
                self.buf.push(l.len() as u8);
                self.buf.extend_from_slice(l.as_bytes());
            }
            self.buf.push(0);
        }

        fn rrecord(&mut self, owner: &[&str], rtype: u16, rdata: &[u8]) {
            self.name(owner);
            self.buf.extend_from_slice(&rtype.to_be_bytes());
            self.buf.extend_from_slice(&1u16.to_be_bytes());
            self.buf.extend_from_slice(&120u32.to_be_bytes());
            self.buf.extend_from_slice(&(rdata.len() as u16).to_be_bytes());
            self.buf.extend_from_slice(rdata);
            self.counts[1] += 1;
        }

        fn finish(mut self) -> Vec<u8> {
            for (i, c) in self.counts.iter().enumerate() {
                let off = 4 + i * 2;
                self.buf[off..off + 2].copy_from_slice(&c.to_be_bytes());
            }
            self.buf
        }
    }

    fn encoded_name(labels: &[&str]) -> Vec<u8> {
        let mut v = Vec::new();
        for l in labels {
            v.push(l.len() as u8);
            v.extend_from_slice(l.as_bytes());
        }
        v.push(0);
        v
    }

    fn full_response() -> Vec<u8> {
        let mut b = DnsBuilder::new_response();
        let instance = ["Orbo Link Pixel 7", "_orbolink", "_tcp", "local"];
        let host = ["pixel7", "local"];
        // PTR
        b.rrecord(&["_orbolink", "_tcp", "local"], RR_PTR, &encoded_name(&instance));
        // SRV
        let mut srv = vec![0, 0, 0, 0];
        srv.extend_from_slice(&LAN_TCP_PORT.to_be_bytes());
        srv.extend_from_slice(&encoded_name(&host));
        b.rrecord(&instance, RR_SRV, &srv);
        // TXT
        b.rrecord(&instance, RR_TXT, b"\x03v=1\x13id=0123456789abcdef");
        // A
        b.rrecord(&host, RR_A, &[192, 168, 1, 50]);
        b.finish()
    }

    #[test]
    fn query_encodes_the_service_ptr_question() {
        let q = build_query();
        assert_eq!(&q[0..12], &[0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0]);
        assert_eq!(&q[12..34], b"\x09_orbolink\x04_tcp\x05local\x00");
        assert_eq!(&q[34..38], &[0, 12, 0, 1]);
        assert_eq!(q.len(), 38);
    }

    #[test]
    fn parses_a_complete_response() {
        let mut c = MdnsCollector::new();
        assert!(c.feed(&full_response()));
        let phones = c.into_phones();
        assert_eq!(
            phones,
            vec![DiscoveredPhone {
                name: "Orbo Link Pixel 7".into(),
                id: Some("0123456789abcdef".into()),
                addr: "192.168.1.50:47821".parse().unwrap(),
            }]
        );
    }

    #[test]
    fn handles_compressed_names() {
        // Hand-built response where SRV/A owners and SRV target use pointers.
        let mut p = vec![0, 0, 0x84, 0x00, 0, 0, 0, 0, 0, 0, 0, 0];
        // offset 12: PTR owner `_orbolink._tcp.local` (22 bytes), then 10 bytes
        // of RR header, so the PTR rdata (the instance name) starts at 44.
        p.extend_from_slice(b"\x09_orbolink\x04_tcp\x05local\x00");
        p.extend_from_slice(&RR_PTR.to_be_bytes());
        p.extend_from_slice(&1u16.to_be_bytes());
        p.extend_from_slice(&120u32.to_be_bytes());
        let instance_off = 44usize;
        let mut instance = Vec::new();
        instance.push(9u8); // "TestPhone" is 9 bytes
        instance.extend_from_slice(b"TestPhone");
        instance.push(0xC0); // pointer back to `_orbolink._tcp.local` at offset 12
        instance.push(12);
        let rdlen = instance.len() as u16;
        p.extend_from_slice(&rdlen.to_be_bytes());
        p.extend_from_slice(&instance);
        // SRV owner: pointer to the "TestPhone" label at instance_off.
        p.push(0xC0);
        p.push(instance_off as u8);
        p.extend_from_slice(&RR_SRV.to_be_bytes());
        p.extend_from_slice(&1u16.to_be_bytes());
        p.extend_from_slice(&120u32.to_be_bytes());
        let srv = [0, 0, 0, 0, 0xBA, 0xCD, 4, b'h', b'o', b's', b't', 0];
        p.extend_from_slice(&(srv.len() as u16).to_be_bytes());
        let host_off = p.len() + 6; // priority/weight/port come before the target name
        p.extend_from_slice(&srv);
        // A record for "host": pointer to the target name inside the SRV rdata.
        p.push(0xC0);
        p.push(host_off as u8);
        p.extend_from_slice(&RR_A.to_be_bytes());
        p.extend_from_slice(&1u16.to_be_bytes());
        p.extend_from_slice(&120u32.to_be_bytes());
        p.extend_from_slice(&4u16.to_be_bytes());
        p.extend_from_slice(&[10, 0, 0, 7]);
        // header counts: ancount = 3 (PTR, SRV, A)
        p[6] = 0;
        p[7] = 3;
        let mut c = MdnsCollector::new();
        assert!(c.feed(&p), "compressed response should parse");
        let phones = c.into_phones();
        assert_eq!(phones.len(), 1);
        assert_eq!(phones[0].name, "TestPhone");
        assert_eq!(phones[0].addr, "10.0.0.7:47821".parse().unwrap());
        assert_eq!(phones[0].id, None);
    }

    #[test]
    fn merges_records_from_separate_packets() {
        let mut c = MdnsCollector::new();
        let mut ptr = DnsBuilder::new_response();
        let instance = ["Office Phone", "_orbolink", "_tcp", "local"];
        ptr.rrecord(&["_orbolink", "_tcp", "local"], RR_PTR, &encoded_name(&instance));
        assert!(c.feed(&ptr.finish()));
        assert!(c.is_empty(), "PTR alone is not yet resolvable");

        let mut srv = DnsBuilder::new_response();
        let host = ["office", "local"];
        let mut srv_data = vec![0, 0, 0, 0];
        srv_data.extend_from_slice(&LAN_TCP_PORT.to_be_bytes());
        srv_data.extend_from_slice(&encoded_name(&host));
        srv.rrecord(&instance, RR_SRV, &srv_data);
        assert!(c.feed(&srv.finish()));

        let mut a = DnsBuilder::new_response();
        a.rrecord(&host, RR_A, &[192, 168, 0, 9]);
        assert!(c.feed(&a.finish()));

        let phones = c.into_phones();
        assert_eq!(phones.len(), 1);
        assert_eq!(phones[0].name, "Office Phone");
        assert_eq!(phones[0].addr, "192.168.0.9:47821".parse().unwrap());
    }

    #[test]
    fn prefers_ipv4_over_ipv6_and_ignores_link_local_v6() {
        let mut c = MdnsCollector::new();
        let instance = ["Phone", "_orbolink", "_tcp", "local"];
        let host = ["phone", "local"];
        let mut ptr = DnsBuilder::new_response();
        ptr.rrecord(&["_orbolink", "_tcp", "local"], RR_PTR, &encoded_name(&instance));
        assert!(c.feed(&ptr.finish()));
        let mut srv = DnsBuilder::new_response();
        let mut srv_data = vec![0, 0, 0, 0];
        srv_data.extend_from_slice(&LAN_TCP_PORT.to_be_bytes());
        srv_data.extend_from_slice(&encoded_name(&host));
        srv.rrecord(&instance, RR_SRV, &srv_data);
        assert!(c.feed(&srv.finish()));
        let mut aaaa = DnsBuilder::new_response();
        let mut v6 = [0u8; 16];
        v6[0] = 0xfe;
        v6[1] = 0x80;
        v6[15] = 1;
        aaaa.rrecord(&host, RR_AAAA, &v6);
        let mut u6 = [0u8; 16];
        u6[0] = 0xfd;
        u6[15] = 9;
        aaaa.rrecord(&host, RR_AAAA, &u6);
        assert!(c.feed(&aaaa.finish()));
        let phones = c.phones();
        assert_eq!(phones[0].addr, "[fd00::9]:47821".parse().unwrap());

        // Adding an IPv4 record makes IPv4 win.
        let mut a = DnsBuilder::new_response();
        a.rrecord(&host, RR_A, &[192, 168, 4, 4]);
        assert!(c.feed(&a.finish()));
        assert_eq!(c.into_phones()[0].addr, "192.168.4.4:47821".parse().unwrap());
    }

    #[test]
    fn ignores_other_services_and_queries() {
        let mut c = MdnsCollector::new();
        let mut other = DnsBuilder::new_response();
        other.rrecord(&["_http", "_tcp", "local"], RR_PTR, &encoded_name(&["printer", "_http", "_tcp", "local"]));
        assert!(c.feed(&other.finish()));
        let mut srv = DnsBuilder::new_response();
        let mut data = vec![0, 0, 0, 0];
        data.extend_from_slice(&80u16.to_be_bytes());
        data.extend_from_slice(&encoded_name(&["printer", "local"]));
        srv.rrecord(&["printer", "_http", "_tcp", "local"], RR_SRV, &data);
        assert!(c.feed(&srv.finish()));
        let mut a = DnsBuilder::new_response();
        a.rrecord(&["printer", "local"], RR_A, &[10, 0, 0, 2]);
        assert!(c.feed(&a.finish()));
        assert!(c.into_phones().is_empty());

        // A standard query (QR=0) is ignored.
        let query = build_query();
        let mut c2 = MdnsCollector::new();
        assert!(!c2.feed(&query));
        assert!(c2.is_empty());
    }

    #[test]
    fn rejects_malformed_and_truncated_packets_without_panicking() {
        let full = full_response();
        for cut in 0..full.len() {
            let mut c = MdnsCollector::new();
            let _ = c.feed(&full[..cut]);
        }
        let mut c = MdnsCollector::new();
        assert!(!c.feed(&[0u8; 11]));
        // Compression pointer loop in the question section must not hang.
        let mut loop_pkt = vec![0, 0, 0x84, 0x00, 0, 1, 0, 0, 0, 0, 0, 0];
        loop_pkt.extend_from_slice(&[0xC0, 0x0C, 0, 12, 0, 1]);
        assert!(!c.feed(&loop_pkt));
        // Truncated label length.
        let mut bad_label = vec![0, 0, 0x84, 0x00, 0, 0, 0, 1, 0, 0, 0, 0];
        bad_label.extend_from_slice(&[63, b'a', b'b']);
        assert!(!c.feed(&bad_label));
    }

    #[test]
    fn usable_ipv4_skips_non_lan_addresses() {
        for skip in ["127.0.0.1", "169.254.10.20", "0.0.0.0", "224.0.0.251", "255.255.255.255"] {
            assert!(!usable_ipv4(skip.parse().unwrap()), "{skip} should be skipped");
        }
        for keep in ["192.168.18.94", "10.0.0.7", "172.16.5.4"] {
            assert!(usable_ipv4(keep.parse().unwrap()), "{keep} should be kept");
        }
    }

    #[test]
    fn txt_id_is_lowercased_and_bounded() {
        let mut c = MdnsCollector::new();
        let instance = ["Phone", "_orbolink", "_tcp", "local"];
        let host = ["phone", "local"];
        let mut ptr = DnsBuilder::new_response();
        ptr.rrecord(&["_orbolink", "_tcp", "local"], RR_PTR, &encoded_name(&instance));
        assert!(c.feed(&ptr.finish()));
        let mut srv = DnsBuilder::new_response();
        let mut srv_data = vec![0, 0, 0, 0];
        srv_data.extend_from_slice(&LAN_TCP_PORT.to_be_bytes());
        srv_data.extend_from_slice(&encoded_name(&host));
        srv.rrecord(&instance, RR_SRV, &srv_data);
        assert!(c.feed(&srv.finish()));
        let mut txt = DnsBuilder::new_response();
        txt.rrecord(&instance, RR_TXT, b"\x13id=AABBCCDDEEFF0011\x03v=1");
        assert!(c.feed(&txt.finish()));
        let mut a = DnsBuilder::new_response();
        a.rrecord(&host, RR_A, &[192, 168, 1, 2]);
        assert!(c.feed(&a.finish()));
        let phones = c.into_phones();
        assert_eq!(phones[0].id.as_deref(), Some("aabbccddeeff0011"));
    }
}
