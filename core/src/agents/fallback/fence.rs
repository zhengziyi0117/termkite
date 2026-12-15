#[derive(Debug, Default)]
pub(super) struct Fence {
    open: Option<(u8, usize)>,
}

impl Fence {
    pub(super) fn contains(&mut self, line: &str) -> bool {
        let parsed = Self::parse(line);
        if let Some((open_ch, open_len)) = self.open {
            if let Some((ch, len, rest)) = parsed {
                if ch == open_ch && len >= open_len && rest.trim().is_empty() {
                    self.open = None;
                }
            }
            return true;
        }
        if let Some((ch, len, rest)) = parsed {
            if ch == b'~' || !rest.contains('`') {
                self.open = Some((ch, len));
                return true;
            }
        }
        false
    }

    fn parse(line: &str) -> Option<(u8, usize, &str)> {
        let s = line.trim_start_matches(' ');
        let bytes = s.as_bytes();
        let &ch = bytes.first()?;
        if ch != b'`' && ch != b'~' {
            return None;
        }
        let len = bytes.iter().take_while(|&&b| b == ch).count();
        (len >= 3).then(|| (ch, len, &s[len..]))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn backtick_nested_and_suffix() {
        let mut fence = Fence::default();
        assert!(!fence.contains("plain"));
        assert!(fence.contains("  ````md"));
        assert!(fence.contains("```"));
        assert!(fence.contains("```` not-close"));
        assert!(fence.contains("code"));
        assert!(fence.contains("  ````  "));
        assert!(!fence.contains("after"));
    }

    #[test]
    fn tilde_and_mismatch() {
        let mut fence = Fence::default();
        assert!(!fence.contains("~~not-fence~~"));
        assert!(!fence.contains("```inline```"));
        assert!(fence.contains(" ~~~rust"));
        assert!(fence.contains("```"));
        assert!(fence.contains("~~~ extra"));
        assert!(fence.contains("~~~~\r"));
        assert!(!fence.contains("outside"));
    }
}
