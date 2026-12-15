//! Events are consumed as they are decoded, without building a second log.
use super::ChatToolCall;

pub(super) type Call = (Option<String>, ChatToolCall);

pub(super) enum AgentEvent {
    User(String),
    Assistant {
        text: String,
        thinking: String,
        tools: Vec<Call>,
    },
    ToolResult {
        id: String,
        output: String,
        status: ToolStatus,
    },
    Compaction(String),
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(super) enum ToolStatus {
    Running,
    Done,
    Error,
    Unknown,
}

impl ToolStatus {
    pub fn label(self) -> &'static str {
        match self {
            Self::Running => "running",
            Self::Done => "done",
            Self::Error => "error",
            Self::Unknown => "unknown",
        }
    }

    pub fn exit_code(record: &serde_json::Value) -> Option<i64> {
        let code = &record["exit_code"];
        code.as_i64().or_else(|| code.as_str()?.trim().parse().ok())
    }

    // Inspect CLI headers only. Text printed by the command is not a status field.
    pub fn command(output: &str, exit_code: Option<i64>, failed: bool) -> Self {
        if failed {
            return Self::Error;
        }
        let code = exit_code.or_else(|| {
            for line in output.lines().take(8).map(str::trim) {
                if line.is_empty()
                    || line.starts_with("Chunk ID:")
                    || line.starts_with("Wall time:")
                {
                    continue;
                }
                for prefix in [
                    "Process exited with code ",
                    "Command exited with code ",
                    "exit status ",
                ] {
                    if let Some(value) = line.strip_prefix(prefix) {
                        return value.trim_end_matches('.').parse().ok();
                    }
                }
                break;
            }
            None
        });
        match code {
            Some(0) => Self::Done,
            Some(_) => Self::Error,
            None => Self::Unknown,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::ToolStatus;
    use super::ToolStatus::*;

    #[test]
    fn command_headers_are_not_arbitrary_output() {
        for line in [
            "Command exited with code 1.",
            "Process exited with code 1",
            "exit status 1",
            "Chunk ID: abc\nWall time: 0.1 seconds\nProcess exited with code -1\nOutput:\nhello",
        ] {
            assert_eq!(ToolStatus::command(line, None, false), Error);
        }
        assert_eq!(
            ToolStatus::command("Process exited with code 0", None, false),
            Done
        );
        assert_eq!(
            ToolStatus::command("Output:\nCommand exited with code 1", None, false),
            Unknown
        );
        assert_eq!(ToolStatus::command("exit status 1", Some(0), false), Done);
        assert_eq!(ToolStatus::command("ok", Some(0), true), Error);
        assert_eq!(ToolStatus::command("unrecognized", None, false), Unknown);
    }
}
