//! Thin process runner used for `adb`, `fastboot`, and `curl`.
//!
//! All device/download operations go through the [`Runner`] trait so tests can
//! inspect the exact argument lists and simulate tool output without spawning
//! processes or touching devices.

use crate::{Error, Result};
use std::process::{Command, Stdio};

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RunSpec {
    pub program: String,
    pub args: Vec<String>,
}

impl RunSpec {
    pub fn new(program: impl Into<String>, args: &[&str]) -> Self {
        RunSpec {
            program: program.into(),
            args: args.iter().map(|s| s.to_string()).collect(),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RunOutput {
    pub code: Option<i32>,
    pub stdout: String,
    pub stderr: String,
}

impl RunOutput {
    pub fn success(&self) -> bool {
        self.code == Some(0)
    }

    pub fn combined(&self) -> String {
        match (self.stdout.trim().is_empty(), self.stderr.trim().is_empty()) {
            (false, false) => format!("{}\n{}", self.stdout.trim(), self.stderr.trim()),
            (false, true) => self.stdout.trim().to_string(),
            (true, false) => self.stderr.trim().to_string(),
            (true, true) => String::new(),
        }
    }

    /// A short description of the exit status for error messages.
    pub fn status_text(&self) -> String {
        match self.code {
            Some(code) => format!("exit code {code}"),
            None => "terminated by a signal".to_string(),
        }
    }
}

pub trait Runner {
    fn run(&self, spec: &RunSpec) -> Result<RunOutput>;
}

/// Runs real processes (stdin closed, stdout/stderr captured).
pub struct ProcessRunner;

impl Runner for ProcessRunner {
    fn run(&self, spec: &RunSpec) -> Result<RunOutput> {
        let output = Command::new(&spec.program)
            .args(&spec.args)
            .stdin(Stdio::null())
            .output()
            .map_err(|e| Error::Msg(format!("could not run `{}`: {e}", spec.program)))?;
        Ok(RunOutput {
            code: output.status.code(),
            stdout: String::from_utf8_lossy(&output.stdout).into_owned(),
            stderr: String::from_utf8_lossy(&output.stderr).into_owned(),
        })
    }
}

#[cfg(test)]
pub(crate) mod test_support {
    use super::*;
    use std::cell::RefCell;

    /// Records every call and answers with a caller-supplied closure.
    pub struct MockRunner {
        pub calls: RefCell<Vec<RunSpec>>,
        responder: Box<dyn Fn(&RunSpec) -> Result<RunOutput>>,
    }

    impl MockRunner {
        pub fn new<F>(responder: F) -> Self
        where
            F: Fn(&RunSpec) -> Result<RunOutput> + 'static,
        {
            MockRunner {
                calls: RefCell::new(Vec::new()),
                responder: Box::new(responder),
            }
        }

        pub fn calls(&self) -> Vec<RunSpec> {
            self.calls.borrow().clone()
        }
    }

    impl Runner for MockRunner {
        fn run(&self, spec: &RunSpec) -> Result<RunOutput> {
            self.calls.borrow_mut().push(spec.clone());
            (self.responder)(spec)
        }
    }

    pub fn out(code: i32, stdout: &str, stderr: &str) -> RunOutput {
        RunOutput {
            code: Some(code),
            stdout: stdout.to_string(),
            stderr: stderr.to_string(),
        }
    }
}
