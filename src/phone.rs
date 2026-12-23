//! Finding the phone, and keeping droidhand running on it.

use crate::adb;
use std::fs;
use std::io::{Error, ErrorKind, Read, Result, Write};
use std::net::TcpStream;
use std::os::unix::fs::PermissionsExt;
use std::path::PathBuf;
use std::thread::sleep;
use std::time::{Duration, Instant};

/// The part that runs on the phone, built by phone/build.sh.
const JAR: &[u8] = include_bytes!("../dist/droidhand.jar");
const DIR: &str = "/data/local/tmp";

/// What a jar is told apart by. Only a changed build matters here, not an attacker.
fn build() -> String {
    let hash = JAR.iter().fold(0xcbf2_9ce4_8422_2325_u64, |h, b| {
        (h ^ u64::from(*b)).wrapping_mul(0x100_0000_01b3)
    });
    format!("{hash:016x}")
}

fn note(name: &str) -> PathBuf {
    let home = std::env::var_os("HOME")
        .map(PathBuf::from)
        .unwrap_or_default();
    let base =
        std::env::var_os("XDG_STATE_HOME").map_or_else(|| home.join(".local/state"), PathBuf::from);
    base.join("droidhand").join(name.replace(
        |c: char| !c.is_ascii_alphanumeric() && c != '.' && c != '-',
        "_",
    ))
}

fn remember(name: &str, value: &str) {
    let path = note(name);
    if let Some(dir) = path.parent() {
        let _ = fs::create_dir_all(dir);
    }
    // These notes contain the phone's address or its private socket name.
    if let Ok(mut file) = fs::File::create(path)
        && file
            .set_permissions(fs::Permissions::from_mode(0o600))
            .is_ok()
    {
        let _ = file.write_all(value.as_bytes());
    }
}

fn recall(name: &str) -> String {
    fs::read_to_string(note(name)).unwrap_or_default()
}

/// The phones adb can use now: serial number and what kind of phone it is.
fn phones() -> Result<Vec<(String, String)>> {
    Ok(adb::host("devices-l")?
        .lines()
        .filter_map(|line| {
            let mut words = line.split_whitespace();
            let serial = words.next()?;
            if words.next()? != "device" {
                return None;
            }
            let kind: Vec<_> = words
                .filter(|w| !w.starts_with("transport_id:") && !w.starts_with("usb:"))
                .collect();
            Some((serial.to_string(), kind.join(" ")))
        })
        .collect())
}

/// Connects to a phone's address and keeps the address for when the connection drops.
pub fn connect(address: &str) -> Result<()> {
    let said = adb::host(&format!("connect:{address}"))?;
    if !said.contains("connected to") {
        return Err(Error::other(said.trim().to_string()));
    }
    let mut known: Vec<String> = recall("addresses")
        .lines()
        .map(String::from)
        .filter(|a| a != address)
        .collect();
    known.insert(0, address.to_string());
    known.truncate(4);
    remember("addresses", &known.join("\n"));
    Ok(())
}

/// Brings back a phone that adb has lost: one that announces itself on the network, then the
/// addresses that worked before.
fn reconnect() {
    let _ = adb::host("reconnect-offline");
    let announced = adb::host("mdns:services").unwrap_or_default();
    let announced = announced
        .lines()
        .filter(|l| l.contains("_adb-tls-connect._tcp") || l.contains("_adb._tcp"))
        .filter_map(|l| l.split_whitespace().last());
    let known = recall("addresses");
    for address in announced.chain(known.lines()) {
        if connect(address).is_ok() {
            break;
        }
    }
}

/// What only this phone says: the number it was made with, and one it drew when it started. One phone
/// shows up twice when it is connected in two ways.
fn itself(serial: &str) -> Option<String> {
    let ask = "getprop ro.serialno; cat /proc/sys/kernel/random/boot_id 2>/dev/null";
    let says = adb::shell(serial, ask).ok()?;
    Some(says.trim().to_string()).filter(|s| !s.is_empty() && s != "unknown")
}

fn choose(
    phones: &[(String, String)],
    serial: Option<&str>,
    itself: &dyn Fn(&str) -> Option<String>,
) -> Result<Option<String>> {
    if let Some(serial) = serial {
        let named = phones.iter().find(|(s, _)| s == serial);
        return Ok(named.map(|p| p.0.clone()));
    }
    let Some((first, _)) = phones.first() else {
        return Ok(None);
    };
    if phones.len() > 1 {
        let number = itself(first);
        if number.is_none() || phones[1..].iter().any(|(s, _)| itself(s) != number) {
            let list: Vec<_> = phones.iter().map(|(s, k)| format!("{s} ({k})")).collect();
            return Err(Error::new(
                ErrorKind::InvalidInput,
                format!(
                    "several phones are connected; choose one with --serial: {}",
                    list.join(", ")
                ),
            ));
        }
    }
    Ok(Some(first.clone()))
}

/// The phone to use: the named one, or the only one there is.
pub fn find(serial: Option<&str>) -> Result<String> {
    for attempt in 0..8 {
        if let Some(phone) = choose(&phones()?, serial, &itself)? {
            return Ok(phone);
        }
        match attempt {
            0 | 3 | 6 => reconnect(),
            _ => sleep(Duration::from_millis(700)),
        }
    }
    Err(Error::new(
        ErrorKind::NotConnected,
        format!(
            "no phone answers{}. On the phone: Settings > Developer options > Wireless debugging, turn it on; then `droidhand connect IP:PORT` with the address shown there",
            serial.map(|s| format!(" as {s}")).unwrap_or_default()
        ),
    ))
}

/// A connection to droidhand on the phone. Wireless adb drops out for a moment now and then; while
/// nothing has been sent, trying again is free.
pub fn reach(serial: &str) -> Result<TcpStream> {
    let until = Instant::now() + Duration::from_secs(8);
    loop {
        match hand(serial) {
            Err(e)
                if Instant::now() < until
                    && !matches!(e.kind(), ErrorKind::NotConnected | ErrorKind::InvalidInput) =>
            {
                reconnect();
                sleep(Duration::from_millis(400));
            }
            other => return other,
        }
    }
}

/// A connection to droidhand on this phone. Starts it there when it is not running, or when it
/// is another build.
pub fn hand(serial: &str) -> Result<TcpStream> {
    let build = build();
    let known = recall(serial);
    if let Some(stream) = attach(serial, &known, &build) {
        return Ok(stream);
    }
    let there = adb::shell(serial, &format!("cat {DIR}/droidhand.name 2>/dev/null"))?;
    if there.trim() != known.trim()
        && let Some(stream) = attach(serial, &there, &build)
    {
        remember(serial, there.trim());
        return Ok(stream);
    }
    // Two callers at once would each start their own and end the other's.
    let _turn = turn(serial)?;
    let there = adb::shell(serial, &format!("cat {DIR}/droidhand.name 2>/dev/null"))?;
    if let Some(stream) = attach(serial, &there, &build) {
        remember(serial, there.trim());
        return Ok(stream);
    }
    start(serial)
}

/// Starts droidhand anew, whatever runs there.
pub fn restart(serial: &str) -> Result<()> {
    let _turn = turn(serial)?;
    start(serial).map(drop)
}

/// Held while droidhand is started on this phone.
fn turn(serial: &str) -> Result<fs::File> {
    let path = note(&format!("{serial}.lock"));
    if let Some(dir) = path.parent() {
        fs::create_dir_all(dir)?;
    }
    let file = fs::File::create(path)?;
    file.lock()?;
    Ok(file)
}

fn attach(serial: &str, note: &str, build: &str) -> Option<TcpStream> {
    let (name, made) = note.trim().split_once(' ')?;
    if made != build {
        return None;
    }
    adb::open(serial, &format!("localabstract:{name}")).ok()
}

/// Starts droidhand on the phone. The socket's name is a secret of adb's shell user, so that no
/// app can answer in its place.
fn start(serial: &str) -> Result<TcpStream> {
    let mut random = [0; 16];
    fs::File::open("/dev/urandom")?.read_exact(&mut random)?;
    let name = random
        .iter()
        .fold(String::from("droidhand-"), |s, b| format!("{s}{b:02x}"));
    let build = build();
    let jar = format!("{DIR}/droidhand.jar");
    // The class name is split up so that the search for the old process does not find this shell.
    // The old process is gone before its jar changes under it.
    adb::shell(
        serial,
        "P=dev.droidhand; pkill -f \"$P[.]Main\"; for i in 1 2 3 4 5 6 7 8 9 10; do pgrep -f \"$P[.]Main\" >/dev/null || break; sleep 0.05; done",
    )?;
    adb::push(serial, &jar, JAR)?;
    adb::shell(
        serial,
        &format!(
            "umask 077; echo '{name} {build}' >{DIR}/droidhand.name; trap '' HUP; P=dev.droidhand; export CLASSPATH={jar}; \
             setsid app_process / $P.Main {name} >{DIR}/droidhand.log 2>&1 </dev/null & sleep 0.1"
        ),
    )?;
    let until = Instant::now() + Duration::from_secs(8);
    while Instant::now() < until {
        if let Ok(stream) = adb::open(serial, &format!("localabstract:{name}")) {
            remember(serial, &format!("{name} {build}"));
            return Ok(stream);
        }
        sleep(Duration::from_millis(30));
    }
    let log = adb::shell(serial, &format!("tail -n 5 {DIR}/droidhand.log")).unwrap_or_default();
    Err(Error::new(
        ErrorKind::NotConnected,
        format!("droidhand did not start on the phone: {}", log.trim()),
    ))
}

/// Stops droidhand and removes its files from the phone.
pub fn remove(serial: &str) -> Result<()> {
    adb::shell(
        serial,
        &format!(
            "P=dev.droidhand; pkill -f \"$P[.]Main\"; rm -f {DIR}/droidhand.jar {DIR}/droidhand.name {DIR}/droidhand.log"
        ),
    )?;
    let _ = fs::remove_file(note(serial));
    Ok(())
}

/// Sends one request. winhand's frames: a little-endian length and JSON, then a length and bytes.
pub fn send(stream: &mut TcpStream, op: &str, deadline: Duration) -> Result<()> {
    stream.set_read_timeout(Some(deadline + Duration::from_secs(2)))?;
    let request = format!(
        "{{\"id\":1,\"deadline_ms\":{},\"op\":{op}}}",
        deadline.as_millis()
    );
    let mut frame = Vec::with_capacity(request.len() + 8);
    frame.extend_from_slice(&(request.len() as u32).to_le_bytes());
    frame.extend_from_slice(request.as_bytes());
    frame.extend_from_slice(&0_u32.to_le_bytes());
    stream.write_all(&frame)
}

pub fn receive(stream: &mut TcpStream) -> Result<(String, Vec<u8>)> {
    let mut part = || -> Result<Vec<u8>> {
        let mut length = [0; 4];
        stream.read_exact(&mut length)?;
        let length = u32::from_le_bytes(length) as usize;
        if length > 64 << 20 {
            return Err(Error::new(
                ErrorKind::InvalidData,
                "a reply that is too large",
            ));
        }
        let mut bytes = vec![0; length];
        stream.read_exact(&mut bytes)?;
        Ok(bytes)
    };
    let reply = part()?;
    let body = part()?;
    Ok((
        String::from_utf8(reply)
            .map_err(|_| Error::new(ErrorKind::InvalidData, "a reply that is not text"))?,
        body,
    ))
}

#[test]
fn same_model_is_not_the_same_phone() {
    let phones = [("one".into(), "same".into()), ("two".into(), "same".into())];
    let which = |two: &'static str| {
        move |serial: &str| Some(if serial == "one" { "A" } else { two }.to_string())
    };
    let pick = |phones: &[(String, String)], serial, id: &dyn Fn(&str) -> Option<String>| {
        choose(phones, serial, id)
    };
    let kind = |r: Result<Option<String>>| r.unwrap_err().kind();
    assert_eq!(
        kind(pick(&phones, None, &which("B"))),
        ErrorKind::InvalidInput
    );
    assert_eq!(
        kind(pick(&phones, None, &|_| None)),
        ErrorKind::InvalidInput
    );
    let one = pick(&phones, None, &which("A")).unwrap();
    assert_eq!(
        one.as_deref(),
        Some("one"),
        "one phone over cable and Wi-Fi"
    );
    let named = pick(&phones, Some("two"), &which("B")).unwrap();
    assert_eq!(named.as_deref(), Some("two"));
    assert_eq!(pick(&phones[..1], Some("two"), &which("B")).unwrap(), None);
    let only = pick(&phones[..1], None, &|_| None).unwrap();
    assert_eq!(only.as_deref(), Some("one"));
}
