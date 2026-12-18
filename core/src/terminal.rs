use serde::Serialize;
use vt100::{Color, Parser};

pub const FLAG_BOLD: u8 = 1 << 0;
pub const FLAG_ITALIC: u8 = 1 << 1;
pub const FLAG_UNDERLINE: u8 = 1 << 2;
pub const FLAG_INVERSE: u8 = 1 << 3;

#[derive(Debug, Clone, Serialize)]
pub struct TerminalSpan {
    pub col: u16,
    pub text: String,
    /// 0 = default, 1..=256 = indexed color (idx + 1), 0x01RRGGBB = RGB truecolor
    pub fg: u32,
    pub bg: u32,
    pub flags: u8,
}

#[derive(Debug, Clone, Serialize)]
pub struct TerminalSnapshot {
    pub generation: u64,
    pub rows: u16,
    pub cols: u16,
    pub cursor_row: u16,
    pub cursor_col: u16,
    pub cursor_visible: bool,
    pub alternate_screen: bool,
    pub scrollback_offset: usize,
    pub title: String,
    pub lines: Vec<Vec<TerminalSpan>>,
}

pub struct TerminalEmulator {
    parser: Parser,
    generation: u64,
    scrollback_offset: usize,
}

impl TerminalEmulator {
    pub fn new(rows: u16, cols: u16) -> Self {
        Self {
            parser: Parser::new(rows.max(4), cols.max(10), 2000),
            generation: 1,
            scrollback_offset: 0,
        }
    }

    pub fn process(&mut self, bytes: &[u8]) {
        if bytes.is_empty() {
            return;
        }
        self.parser.process(bytes);
        // When new output arrives while at the bottom, keep pinned to live screen.
        if self.scrollback_offset == 0 {
            self.parser.set_scrollback(0);
        }
        self.generation = self.generation.wrapping_add(1);
    }

    pub fn resize(&mut self, rows: u16, cols: u16) {
        let rows = rows.max(4);
        let cols = cols.max(10);
        let (cur_rows, cur_cols) = self.parser.screen().size();
        if cur_rows == rows && cur_cols == cols {
            return;
        }
        self.parser.set_size(rows, cols);
        self.generation = self.generation.wrapping_add(1);
    }

    pub fn set_scrollback(&mut self, offset: usize) {
        self.parser.set_scrollback(offset);
        self.scrollback_offset = self.parser.screen().scrollback();
        self.generation = self.generation.wrapping_add(1);
    }

    pub fn generation(&self) -> u64 {
        self.generation
    }

    pub fn snapshot(&self) -> TerminalSnapshot {
        let screen = self.parser.screen();
        let (rows, cols) = screen.size();
        let (cursor_row, cursor_col) = screen.cursor_position();
        let mut lines = Vec::with_capacity(rows as usize);

        for row in 0..rows {
            let mut spans: Vec<TerminalSpan> = Vec::new();
            let mut current: Option<(TerminalSpan, u16)> = None;

            for col in 0..cols {
                let Some(cell) = screen.cell(row, col) else {
                    continue;
                };
                if cell.is_wide_continuation() {
                    continue;
                }
                let fg = encode_color(cell.fgcolor());
                let bg = encode_color(cell.bgcolor());
                let mut flags = 0u8;
                if cell.bold() {
                    flags |= FLAG_BOLD;
                }
                if cell.italic() {
                    flags |= FLAG_ITALIC;
                }
                if cell.underline() {
                    flags |= FLAG_UNDERLINE;
                }
                if cell.inverse() {
                    flags |= FLAG_INVERSE;
                }

                let ch = cell.contents();
                let glyph = if ch.is_empty() { " " } else { &ch };
                let cell_cols: u16 = if cell.is_wide() { 2 } else { 1 };

                match current.as_mut() {
                    Some((span, next_col))
                        if span.fg == fg
                            && span.bg == bg
                            && span.flags == flags
                            && *next_col == col =>
                    {
                        span.text.push_str(glyph);
                        *next_col = next_col.saturating_add(cell_cols);
                    }
                    _ => {
                        if let Some((span, _)) = current.take() {
                            spans.push(span);
                        }
                        current = Some((
                            TerminalSpan {
                                col,
                                text: glyph.to_owned(),
                                fg,
                                bg,
                                flags,
                            },
                            col.saturating_add(cell_cols),
                        ));
                    }
                }
            }
            if let Some((span, _)) = current {
                spans.push(span);
            }
            // Trim trailing default-colored spaces for fast rendering.
            while let Some(last) = spans.last_mut() {
                if last.bg == 0 && (last.flags & (FLAG_INVERSE | FLAG_UNDERLINE)) == 0 {
                    let trimmed = last.text.trim_end_matches(' ');
                    if trimmed.is_empty() {
                        spans.pop();
                        continue;
                    } else if trimmed.len() != last.text.len() {
                        last.text.truncate(trimmed.len());
                    }
                }
                break;
            }
            lines.push(spans);
        }

        TerminalSnapshot {
            generation: self.generation,
            rows,
            cols,
            cursor_row,
            cursor_col,
            cursor_visible: !screen.hide_cursor() && self.scrollback_offset == 0,
            alternate_screen: screen.alternate_screen(),
            scrollback_offset: self.scrollback_offset,
            title: screen.title().to_owned(),
            lines,
        }
    }
}

fn encode_color(color: Color) -> u32 {
    match color {
        Color::Default => 0,
        Color::Idx(idx) => u32::from(idx) + 1,
        Color::Rgb(r, g, b) => {
            0x0100_0000 | (u32::from(r) << 16) | (u32::from(g) << 8) | u32::from(b)
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_ansi_colors_and_cjk() {
        let mut emu = TerminalEmulator::new(24, 80);
        emu.process(b"\x1b[32;1mhello\x1b[0m \xe4\xb8\xad\xe6\x96\x87");
        let snap = emu.snapshot();
        assert_eq!(snap.rows, 24);
        assert_eq!(snap.cols, 80);
        let row0 = &snap.lines[0];
        assert!(row0
            .iter()
            .any(|s| s.text.contains("hello") && (s.flags & FLAG_BOLD) != 0));
        assert!(row0.iter().any(|s| s.col == 5 && s.text == " 中文"));
    }

    #[test]
    fn coalesces_full_screen_cjk_spans_compactly() {
        let mut emu = TerminalEmulator::new(32, 80);
        let row_cjk = "中".repeat(40);
        for i in 0..32 {
            if i > 0 {
                emu.process(b"\r\n");
            }
            emu.process(row_cjk.as_bytes());
        }
        let snap = emu.snapshot();
        let total_spans: usize = snap.lines.iter().map(Vec::len).sum();
        assert_eq!(total_spans, 32);
        let json = serde_json::to_string(&snap).unwrap();
        assert!(
            json.len() < 10_000,
            "expected compact CJK snapshot JSON (<10KB), got {} bytes",
            json.len()
        );
    }
}
