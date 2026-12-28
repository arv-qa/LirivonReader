//! Tells sites apart by the public suffix list, for adblock-rust. Its own copy of the list is
//! compiled to code and takes about 0.8 MB, against 0.16 MB for the text used here.

use adblock::url_parser::{set_domain_resolver, ResolvesDomain};
use std::collections::HashSet;
use std::sync::Once;

/// The rules of <https://publicsuffix.org> (MPL-2.0), one a line, as the psl crate 2.1.281 has them,
/// with other scripts written as in addresses (xn--).
const RULES: &str = include_str!("public_suffix_list.txt");

/// Call before any other use of adblock-rust, which panics without it. Only the first call does anything.
pub fn use_public_suffixes() {
    static ONCE: Once = Once::new();
    ONCE.call_once(|| {
        let _ = set_domain_resolver(Box::new(PublicSuffixes(RULES.lines().collect())));
    });
}

struct PublicSuffixes(HashSet<&'static str>);

impl PublicSuffixes {
    /// Where the public suffix of `host` starts, such as at "co.uk" in "a.b.co.uk".
    fn suffix_start(&self, host: &str) -> usize {
        let mut start = 0;
        // From the longest ending to the shortest, so the first rule that fits is the one that counts.
        loop {
            let ending = &host[start..];
            let Some(dot) = ending.find('.') else { return start };
            let shorter = &ending[dot + 1..];
            if self.0.contains(format!("!{ending}").as_str()) {
                return start + dot + 1;
            }
            if self.0.contains(ending) || self.0.contains(format!("*.{shorter}").as_str()) {
                return start;
            }
            start += dot + 1;
        }
    }
}

impl ResolvesDomain for PublicSuffixes {
    fn get_host_domain(&self, host: &str) -> (usize, usize) {
        // An IP address is a site by itself.
        if host.rsplit('.').next().is_some_and(|last| last.bytes().all(|b| b.is_ascii_digit())) {
            return (0, host.len());
        }
        let suffix = self.suffix_start(host);
        // The site is the suffix and the one name before it.
        let start = if suffix == 0 { 0 } else { host[..suffix - 1].rfind('.').map_or(0, |dot| dot + 1) };
        (start, host.len())
    }

    fn is_public_suffix(&self, domain: &str) -> bool {
        self.suffix_start(domain) == 0
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn finds_the_site_of_a_host() {
        let suffixes = PublicSuffixes(RULES.lines().collect());
        let site = |host: &'static str| &host[suffixes.get_host_domain(host).0..];
        assert_eq!(site("www.example.com"), "example.com");
        assert_eq!(site("a.b.co.uk"), "b.co.uk");
        assert_eq!(site("example.com"), "example.com");
        assert_eq!(site("a.my-novel.blogspot.com"), "my-novel.blogspot.com");
        // A wildcard rule (*.ck) and its exception (!www.ck).
        assert_eq!(site("a.b.c.ck"), "b.c.ck");
        assert_eq!(site("a.www.ck"), "www.ck");
        assert_eq!(site("a.b.unlisted"), "b.unlisted");
        assert_eq!(site("localhost"), "localhost");
        assert_eq!(site("10.0.0.1"), "10.0.0.1");
        assert_eq!(site("a.b.xn--55qx5d.cn"), "b.xn--55qx5d.cn");
        assert!(suffixes.is_public_suffix("co.uk"));
        assert!(!suffixes.is_public_suffix("example.co.uk"));
    }
}
