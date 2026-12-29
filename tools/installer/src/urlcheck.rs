//! URL rules for downloads.
//!
//! Downloads only ever happen for a URL the user passed explicitly. The
//! Installer requires HTTPS, except for loopback hosts (`127.0.0.1`,
//! `localhost`, `[::1]`) where plain HTTP is allowed for local servers and
//! tests. Anything ambiguous (credentials, whitespace, bad ports, missing
//! host) is rejected.

use crate::{fail, Result};

pub const MAX_URL_LEN: usize = 2048;

/// `true` when `host` (as parsed by [`validate_download_url`], with brackets
/// kept for IPv6) only ever refers to this machine.
pub fn is_loopback_host(host: &str) -> bool {
    let h = host.to_ascii_lowercase();
    h == "127.0.0.1" || h == "localhost" || h == "[::1]"
}

fn valid_port(port: &str) -> bool {
    if port.is_empty() || port.len() > 5 || !port.bytes().all(|b| b.is_ascii_digit()) {
        return false;
    }
    matches!(port.parse::<u16>(), Ok(1..=65535))
}

fn valid_hostname(host: &str) -> bool {
    if host.is_empty() || host.len() > 253 {
        return false;
    }
    if host.starts_with('.') || host.ends_with('.') || host.contains("..") {
        return false;
    }
    host.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'.')
}

/// Validates a download URL and returns an error explaining the rule when it
/// is not allowed. Accepted: `https://host[:port]/...` and
/// `http://127.0.0.1[:port]/...`, `http://localhost[:port]/...`,
/// `http://[::1][:port]/...`.
pub fn validate_download_url(url: &str) -> Result<()> {
    if url.is_empty() {
        return fail("URL is empty");
    }
    if url.len() > MAX_URL_LEN {
        return fail(format!("URL is too long ({} characters; limit {MAX_URL_LEN})", url.len()));
    }
    if url.chars().any(|c| c.is_whitespace() || c.is_control()) {
        return fail("URL must not contain spaces or control characters");
    }
    if url.contains('\\') {
        return fail("URL must not contain backslashes");
    }

    let (scheme, rest) = if let Some(r) = url.strip_prefix("https://") {
        ("https", r)
    } else if let Some(r) = url.strip_prefix("http://") {
        ("http", r)
    } else {
        return fail(format!(
            "unsupported URL `{url}`: it must start with https:// (plain http:// is allowed only for loopback hosts 127.0.0.1, localhost, [::1])"
        ));
    };

    let authority_end = rest.find(['/', '?', '#']).unwrap_or(rest.len());
    let authority = &rest[..authority_end];
    if authority.is_empty() {
        return fail(format!("URL `{url}` has no host"));
    }
    if authority.contains('@') {
        return fail(format!("URL `{url}` must not contain a user name or password"));
    }

    let (host, port) = if let Some(stripped) = authority.strip_prefix('[') {
        let Some(close) = stripped.find(']') else {
            return fail(format!("URL `{url}` has an unclosed IPv6 address"));
        };
        let host = &authority[..close + 2]; // includes the brackets
        let after = &stripped[close + 1..];
        let port = if after.is_empty() {
            None
        } else if let Some(p) = after.strip_prefix(':') {
            Some(p)
        } else {
            return fail(format!("URL `{url}` has an invalid host"));
        };
        if host == "[]" {
            return fail(format!("URL `{url}` has an empty host"));
        }
        (host.to_string(), port)
    } else {
        let mut parts = authority.split(':');
        let host = parts.next().unwrap_or("");
        let port = parts.next();
        if parts.next().is_some() {
            return fail(format!("URL `{url}` has an invalid host (put IPv6 addresses in brackets)"));
        }
        if !valid_hostname(host) {
            return fail(format!("URL `{url}` has an invalid host `{host}`"));
        }
        (host.to_string(), port)
    };

    if let Some(port) = port {
        if !valid_port(port) {
            return fail(format!("URL `{url}` has an invalid port `{port}`"));
        }
    }

    if scheme == "http" && !is_loopback_host(&host) {
        return fail(format!(
            "plain http:// is allowed only for loopback hosts (127.0.0.1, localhost, [::1]); use https:// for `{host}`"
        ));
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn https_urls_are_accepted() {
        validate_download_url("https://example.org/orbo/catalog.json").unwrap();
        validate_download_url("https://example.org:8443/path/file.img?x=1#frag").unwrap();
        validate_download_url("https://127.0.0.1/file").unwrap();
        validate_download_url("https://[2001:db8::1]:4443/x").unwrap();
        validate_download_url("https://sub.domain.example/a%20b").unwrap();
    }

    #[test]
    fn loopback_http_is_allowed() {
        validate_download_url("http://127.0.0.1:8080/catalog.json").unwrap();
        validate_download_url("http://localhost/file").unwrap();
        validate_download_url("http://LOCALHOST:9000/x").unwrap();
        validate_download_url("http://[::1]:8099/x").unwrap();
    }

    #[test]
    fn non_loopback_http_is_rejected() {
        let e = validate_download_url("http://example.org/file").unwrap_err().to_string();
        assert!(e.contains("https://"), "{e}");
        let e = validate_download_url("http://10.0.2.2:8099/file").unwrap_err().to_string();
        assert!(e.contains("loopback"), "{e}");
    }

    #[test]
    fn malformed_and_dangerous_urls_are_rejected() {
        for bad in [
            "",
            "ftp://example.org/x",
            "example.org/x",
            "https://",
            "https:///path",
            "https://user:pw@example.org/x",
            "https://example.org/a b",
            "https://example.org/a\rb",
            "https://exa mple.org/",
            "https://example.org:0/x",
            "https://example.org:99999/x",
            "https://example.org:abc/x",
            "https://example.org:80:90/x",
            "https://[::1/x",
            "https://[]/x",
            "https://exa\\mple.org/x",
            "https://.example.org/x",
            "https://example..org/x",
        ] {
            assert!(validate_download_url(bad).is_err(), "should reject {bad:?}");
        }
    }
}
