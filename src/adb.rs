//! The few requests of the adb server's protocol that droidhand needs. Talking to the server
//! directly saves starting `adb` for every call, and needs no forwarded port that other
//! programs on this computer could use.

use std::io::{Error, ErrorKind, Read, Result, Write};
use std::net::{Ipv4Addr, TcpStream};
use std::path::PathBuf;
use std::process::{Command, Stdio};
use std::time::Duration;

fn port() -> u16 {
    std::env::var("ANDROID_ADB_SERVER_PORT")
        .ok()
        .and_then(|p| p.parse().ok())
        .unwrap_or(5037)
}

/// The adb program, for starting its server.
fn program() -> PathBuf {
    let home = std::env::var_os("HOME")
        .map(PathBuf::from)
        .unwrap_or_default();
    let sdk = ["ANDROID_HOME", "ANDROID_SDK_ROOT"]
        .iter()
        .filter_map(std::env::var_os)
        .map(PathBuf::from)
        .chain([home.join("Library/Android/sdk"), home.join("Android/Sdk")])
        .map(|dir| dir.join("platform-tools/adb"));
    let usual = [
        "/opt/homebrew/bin/adb",
        "/usr/local/bin/adb",
        "/usr/bin/adb",
    ]
    .map(PathBuf::from);
    let path = std::env::var_os("PATH").unwrap_or_default();
    let found = std::env::split_paths(&path)
        .map(|dir| dir.join("adb"))
        .chain(sdk)
        .chain(usual)
        .find(|p| p.is_file());
    found.unwrap_or_else(|| "adb".into())
}

fn server() -> Result<TcpStream> {
    let address = (Ipv4Addr::LOCALHOST, port());
    let stream = match TcpStream::connect(address) {
        Err(e) if e.kind() == ErrorKind::ConnectionRefused => {
            Command::new(program())
                .arg("start-server")
                .stdin(Stdio::null())
                .stdout(Stdio::null())
                .stderr(Stdio::null())
                .status()
                .map_err(|e| {
                    Error::new(
                        e.kind(),
                        format!("adb is not running and could not be started: {e}"),
                    )
                })?;
            TcpStream::connect(address)?
        }
        other => other?,
    };
    stream.set_nodelay(true)?;
    stream.set_read_timeout(Some(Duration::from_secs(20)))?;
    Ok(stream)
}

fn text(stream: &mut impl Read) -> Result<String> {
    let mut length = [0; 4];
    stream.read_exact(&mut length)?;
    let length = std::str::from_utf8(&length)
        .ok()
        .and_then(|n| usize::from_str_radix(n, 16).ok())
        .ok_or_else(|| Error::new(ErrorKind::InvalidData, "unexpected answer from adb"))?;
    let mut text = vec![0; length];
    stream.read_exact(&mut text)?;
    Ok(String::from_utf8_lossy(&text).into_owned())
}

fn ask(stream: &mut TcpStream, request: &str) -> Result<()> {
    stream.write_all(format!("{:04x}{request}", request.len()).as_bytes())?;
    let mut status = [0; 4];
    stream.read_exact(&mut status)?;
    if &status == b"OKAY" {
        Ok(())
    } else {
        Err(Error::other(text(stream)?))
    }
}

/// Asks the server itself, such as for its list of phones.
pub fn host(request: &str) -> Result<String> {
    let mut stream = server()?;
    ask(&mut stream, &format!("host:{request}"))?;
    text(&mut stream)
}

/// Opens a service on a phone and returns the connection to it.
pub fn open(serial: &str, service: &str) -> Result<TcpStream> {
    let mut stream = server()?;
    ask(&mut stream, &format!("host:transport:{serial}"))?;
    ask(&mut stream, service)?;
    Ok(stream)
}

/// Runs a command on the phone and returns what it printed.
pub fn shell(serial: &str, command: &str) -> Result<String> {
    let mut out = Vec::new();
    open(serial, &format!("exec:{command}"))?.read_to_end(&mut out)?;
    Ok(String::from_utf8_lossy(&out).into_owned())
}

/// Writes a file on the phone, readable by its owner only.
pub fn push(serial: &str, path: &str, bytes: &[u8]) -> Result<()> {
    let mut stream = open(serial, "sync:")?;
    let mut request = Vec::with_capacity(bytes.len() + 200);
    let mut part = |id: &[u8; 4], n: usize, data: &[u8]| {
        request.extend_from_slice(id);
        request.extend_from_slice(&(n as u32).to_le_bytes());
        request.extend_from_slice(data);
    };
    let name = format!("{path},{}", 0o100600);
    part(b"SEND", name.len(), name.as_bytes());
    for chunk in bytes.chunks(64 * 1024) {
        part(b"DATA", chunk.len(), chunk);
    }
    part(b"DONE", 0, &[]);
    stream.write_all(&request)?;
    let mut answer = [0; 8];
    stream.read_exact(&mut answer)?;
    if answer.starts_with(b"OKAY") {
        return Ok(());
    }
    let mut why = vec![0; u32::from_le_bytes(answer[4..].try_into().unwrap()).min(4096) as usize];
    stream.read_exact(&mut why)?;
    Err(Error::other(String::from_utf8_lossy(&why).into_owned()))
}
