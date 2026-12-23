//! `droidhand`: reads and drives an Android phone for agents, through adb.

mod adb;
mod phone;
mod text;

use std::fs::OpenOptions;
use std::io::{ErrorKind, Read, Write};
use std::os::unix::fs::OpenOptionsExt;
use std::path::PathBuf;
use std::process::ExitCode;
use std::time::Duration;

const HELP: &str = "\
droidhand: read and drive an Android phone, for agents

Usage:
  droidhand call --op JSON|-     send one request; prints one JSON reply
      --text                     print what each step did and the screen as plain text instead
      --out-body FILE            write the picture of a capture here
      --deadline-ms N            give up after N ms (default 30000)
  droidhand status               the phone, and the droidhand that runs on it
  droidhand connect IP:PORT      connect adb to a phone and remember the address
  droidhand restart              start droidhand on the phone anew
  droidhand remove               stop it and delete its files from the phone
  droidhand version

  --serial S                     which phone, when several are connected (or DROIDHAND_SERIAL)

The first call starts droidhand on the phone; nothing is installed there. Requests use the winhand
protocol: windows, observe, act, batch, launch, wait_change, capture. `tree` prints every node.
Places in a listing are on a screen whose longer side is 1280.

Exit codes: 0 ok, 1 the request or one of its steps failed, 2 usage, 5 nothing was sent (no phone)
";

fn main() -> ExitCode {
    let mut args = std::env::args().skip(1);
    let command = args.next().unwrap_or_default();
    let usage = |why: &str| {
        eprintln!("droidhand: {why}\n\n{HELP}");
        ExitCode::from(2)
    };
    let (mut op, mut out, mut deadline, mut address) = (None, None, 30_000_u64, None);
    let mut words = false;
    let mut serial = std::env::var("DROIDHAND_SERIAL")
        .ok()
        .filter(|s| !s.is_empty());
    while let Some(flag) = args.next() {
        if !flag.starts_with("--") && command == "connect" && address.is_none() {
            address = Some(flag);
            continue;
        }
        if flag == "--text" && command == "call" {
            words = true;
            continue;
        }
        let Some(value) = args.next() else {
            return usage(&format!("{flag} needs a value"));
        };
        match flag.as_str() {
            "--op" if command == "call" => op = Some(value),
            "--out-body" if command == "call" => out = Some(PathBuf::from(value)),
            "--deadline-ms" if command == "call" => match value.parse() {
                Ok(ms) => deadline = ms,
                Err(_) => return usage("--deadline-ms takes a number"),
            },
            "--serial" => serial = Some(value),
            _ => return usage(&format!("unknown option {flag}")),
        }
    }
    let serial = serial.as_deref();
    let done = match command.as_str() {
        "" | "help" | "--help" | "-h" => {
            print!("{HELP}");
            return ExitCode::SUCCESS;
        }
        "version" | "--version" => {
            println!("droidhand {}", env!("CARGO_PKG_VERSION"));
            return ExitCode::SUCCESS;
        }
        "call" => {
            let Some(mut op) = op else {
                return usage("call needs --op");
            };
            if op == "-" {
                op.clear();
                if let Err(e) = std::io::stdin().read_to_string(&mut op) {
                    return usage(&format!("could not read the request: {e}"));
                }
            }
            return call(
                serial,
                op.trim(),
                out,
                Duration::from_millis(deadline.clamp(1, 600_000)),
                words,
            );
        }
        "status" => phone::find(serial).and_then(|serial| {
            println!("phone: {serial}");
            let mut stream = phone::hand(&serial)?;
            phone::send(&mut stream, "{\"method\":\"ping\"}", Duration::from_secs(5))?;
            let reply = phone::receive(&mut stream)?.0;
            let words = text::Json::parse(&reply).map(|r| r.get("result").clone());
            let words = words.unwrap_or(text::Json::Null);
            println!(
                "droidhand {}: {}",
                words.text("version"),
                words.text("says")
            );
            Ok(())
        }),
        "connect" => match address {
            Some(address) => phone::connect(&address),
            None => return usage("connect needs IP:PORT"),
        },
        "restart" => phone::find(serial).and_then(|serial| phone::restart(&serial)),
        "remove" => phone::find(serial).and_then(|serial| phone::remove(&serial)),
        other => return usage(&format!("unknown command {other}")),
    };
    match done {
        Ok(()) => ExitCode::SUCCESS,
        Err(e) => {
            eprintln!("droidhand: {e}");
            ExitCode::FAILURE
        }
    }
}

/// Whether a request only looks, so that it may be sent again when its answer was lost.
fn only_looks(op: &str) -> bool {
    // Only a request that is known as a whole. JSON escapes and keys given twice could hide an action.
    let looks = [
        r#"{"method":"ping"}"#,
        r#"{"method":"windows"}"#,
        r#"{"method":"tree"}"#,
        r#"{"method":"observe"}"#,
        r#"{"method":"capture"}"#,
        r#"{"method":"batch","steps":[],"observe":true,"capture":false}"#,
    ];
    looks.contains(&op)
}

#[test]
fn lost_replies_do_not_replay_actions() {
    assert!(only_looks(r#"{"method":"observe"}"#));
    assert!(!only_looks(r#"{"method":"\u0061ct"}"#));
    assert!(!only_looks(r#"{"method":"observe","method":"shutdown"}"#));
    assert!(!only_looks(
        r#"{"method":"batch","steps":[{"step":"expect"}]}"#
    ));
    assert!(only_looks(
        r#"{"method":"batch","steps":[],"observe":true,"capture":false}"#
    ));
    assert!(!only_looks(
        r#"{"method":"batch","steps":[],"steps":[{"step":"act"}]}"#
    ));
    assert!(!only_looks(
        r#"{"method":"batch","steps":[],"st\u0065ps":[{"step":"act"}]}"#
    ));
    assert!(!only_looks(
        r#"{"method":"batch","steps":[],'steps':[{'step':'act'}]}"#
    ));
}

fn call(
    serial: Option<&str>,
    op: &str,
    out: Option<PathBuf>,
    deadline: Duration,
    words: bool,
) -> ExitCode {
    let serial = match phone::find(serial) {
        Ok(serial) => serial,
        Err(e) => {
            eprintln!("droidhand: {e}. Nothing was sent");
            return ExitCode::from(5);
        }
    };
    let ask = || -> std::io::Result<_> {
        let mut stream = phone::reach(&serial)?;
        Ok(phone::send(&mut stream, op, deadline).and_then(|()| phone::receive(&mut stream)))
    };
    let answer = match ask() {
        Ok(Err(_)) if only_looks(op) => ask(),
        other => other,
    };
    match answer {
        Err(e) => {
            eprintln!("droidhand: {e}. Nothing was sent");
            ExitCode::from(5)
        }
        Ok(Ok((reply, body))) => {
            if let Some(out) = out.filter(|_| !body.is_empty()) {
                let written = OpenOptions::new()
                    .write(true)
                    .truncate(true)
                    .create(true)
                    .mode(0o600)
                    .open(&out)
                    .and_then(|mut f| f.write_all(&body));
                if let Err(e) = written {
                    eprintln!("droidhand: could not write {}: {e}", out.display());
                    return ExitCode::FAILURE;
                }
            }
            match text::Json::parse(&reply).filter(|_| words) {
                Some(reply) => print!("{}", text::show(&reply)),
                None => println!("{reply}"),
            }
            if reply.starts_with("{\"id\":1,\"ok\":true") {
                ExitCode::SUCCESS
            } else {
                ExitCode::FAILURE
            }
        }
        Ok(Err(e)) => {
            let why = if e.kind() == ErrorKind::UnexpectedEof {
                "the connection to the phone broke".into()
            } else {
                e.to_string()
            };
            eprintln!("droidhand: outcome unknown: {why}; look before you repeat it");
            ExitCode::FAILURE
        }
    }
}
