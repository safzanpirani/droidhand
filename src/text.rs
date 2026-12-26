//! A reply for people and for agents that read text: what each step did, then the screen.

use std::fmt::Write;

#[derive(Debug, Clone, PartialEq)]
pub enum Json {
    Null,
    Bool(bool),
    Number(f64),
    Text(String),
    List(Vec<Json>),
    Map(Vec<(String, Json)>),
}

impl Json {
    pub fn parse(source: &str) -> Option<Json> {
        let mut at = Parser(source.chars().peekable());
        let value = at.value(0)?;
        at.space();
        at.0.next().is_none().then_some(value)
    }

    pub fn get(&self, key: &str) -> &Json {
        match self {
            Json::Map(all) => all
                .iter()
                .find(|(k, _)| k == key)
                .map_or(&Json::Null, |(_, v)| v),
            _ => &Json::Null,
        }
    }

    pub fn text(&self, key: &str) -> &str {
        match self.get(key) {
            Json::Text(s) => s,
            _ => "",
        }
    }

    fn list(&self, key: &str) -> &[Json] {
        match self.get(key) {
            Json::List(all) => all,
            _ => &[],
        }
    }

    fn is(&self, key: &str) -> bool {
        self.get(key) == &Json::Bool(true)
    }
}

struct Parser<'a>(std::iter::Peekable<std::str::Chars<'a>>);

impl Parser<'_> {
    fn space(&mut self) {
        while self.0.next_if(|c| c.is_ascii_whitespace()).is_some() {}
    }

    fn take(&mut self, c: char) -> Option<()> {
        self.space();
        self.0.next_if_eq(&c).map(drop)
    }

    fn value(&mut self, depth: usize) -> Option<Json> {
        if depth > 64 {
            return None;
        }
        self.space();
        match self.0.peek()? {
            '"' => self.string().map(Json::Text),
            '[' => {
                self.take('[')?;
                let mut all = Vec::new();
                while self.take(']').is_none() {
                    if !all.is_empty() {
                        self.take(',')?;
                    }
                    all.push(self.value(depth + 1)?);
                }
                Some(Json::List(all))
            }
            '{' => {
                self.take('{')?;
                let mut all = Vec::new();
                while self.take('}').is_none() {
                    if !all.is_empty() {
                        self.take(',')?;
                    }
                    self.space();
                    let key = self.string()?;
                    self.take(':')?;
                    all.push((key, self.value(depth + 1)?));
                }
                Some(Json::Map(all))
            }
            _ => {
                let mut word = String::new();
                while let Some(c) = self
                    .0
                    .next_if(|c| c.is_ascii_alphanumeric() || "+-.".contains(*c))
                {
                    word.push(c);
                }
                match word.as_str() {
                    "true" => Some(Json::Bool(true)),
                    "false" => Some(Json::Bool(false)),
                    "null" => Some(Json::Null),
                    number => number.parse().ok().map(Json::Number),
                }
            }
        }
    }

    fn string(&mut self) -> Option<String> {
        self.0.next_if_eq(&'"')?;
        let mut out = String::new();
        loop {
            match self.0.next()? {
                '"' => return Some(out),
                '\\' => match self.0.next()? {
                    'n' => out.push('\n'),
                    't' => out.push('\t'),
                    'r' => out.push('\r'),
                    'b' => out.push('\u{8}'),
                    'f' => out.push('\u{c}'),
                    'u' => {
                        let mut code = self.unit()?;
                        if (0xd800..0xdc00).contains(&code) {
                            self.0.next_if_eq(&'\\')?;
                            self.0.next_if_eq(&'u')?;
                            let low = self.unit()?.checked_sub(0xdc00)?;
                            code = 0x10000 + ((code - 0xd800) << 10) + low;
                        }
                        out.push(char::from_u32(code)?);
                    }
                    c => out.push(c),
                },
                c => out.push(c),
            }
        }
    }

    fn unit(&mut self) -> Option<u32> {
        (0..4).try_fold(0, |n, _| Some(n * 16 + self.0.next()?.to_digit(16)?))
    }
}

/// One line for each step, then the screen that the request ended on.
pub fn show(reply: &Json) -> String {
    let result = reply.get("result");
    let mut out = String::new();
    let steps = result.list("steps");
    for (i, step) in steps.iter().enumerate() {
        let did = step.get("result");
        let mut said: Vec<_> = ["read", "detail"]
            .iter()
            .map(|k| did.text(k).to_string())
            .filter(|s| !s.is_empty())
            .collect();
        if !did.text("value").is_empty() {
            let value = did.text("value").replace('\n', "\\n");
            said.push(format!("carried on as \"{value}\""));
        }
        let line = if step.is("ok") {
            format!("done {}", said.join("; "))
        } else {
            why(step.get("error"))
        };
        let _ = writeln!(out, "{}. {}", i + 1, line.trim_end());
    }
    if !reply.is("ok") {
        let failed = match result.get("failed_step") {
            Json::Number(n) => format!("Step {n} failed. "),
            _ => format!("{}\n", why(reply.get("error"))),
        };
        let sent = if reply.get("error").is("sent") {
            "Something was sent to the phone: look before you repeat it."
        } else {
            "Nothing was sent to the phone."
        };
        let _ = writeln!(out, "{failed}{sent}");
    }
    let after = if result.get("compact_text") == &Json::Null {
        result.get("after")
    } else {
        result
    };
    if after.get("compact_text") != &Json::Null {
        if !out.is_empty() {
            out.push('\n');
        }
        let title = after.text("title");
        let _ = write!(out, "{}", after.text("app"));
        if !title.is_empty() && title != after.text("app") {
            let _ = write!(out, " · {title}");
        }
        for (is, says) in [
            ("locked", "locked: its owner has to unlock it"),
            ("keyboard", "the keyboard is open"),
            ("only_changes", "only what is new or reads differently"),
        ] {
            if after.is(is) {
                let _ = write!(out, " · {says}");
            }
        }
        let _ = writeln!(out, "\n{}", after.text("compact_text").trim_end());
        for (key, says) in [
            ("gone", "Gone"),
            ("others", "Also on the screen"),
            ("toasts", "Shown for a moment"),
        ] {
            let all: Vec<_> = after.list(key).iter().map(plain).collect();
            if !all.is_empty() {
                let _ = writeln!(out, "{says}: {}", all.join(", "));
            }
        }
        for key in ["moving", "touches"] {
            if !after.text(key).is_empty() {
                let _ = writeln!(out, "{}", after.text(key));
            }
        }
    } else if steps.is_empty() && reply.is("ok") {
        for key in ["says", "tree", "detail"] {
            if !result.text(key).is_empty() {
                let _ = writeln!(out, "{}", result.text(key));
            }
        }
    }
    out
}

fn plain(value: &Json) -> String {
    match value {
        Json::Text(s) => s.clone(),
        Json::Number(n) => n.to_string(),
        _ => String::new(),
    }
}

fn why(error: &Json) -> String {
    let mut line = format!("FAILED {}: {}", error.text("code"), error.text("message"));
    if !error.text("hint").is_empty() {
        let _ = write!(line, "; {}", error.text("hint"));
    }
    line
}

#[test]
fn a_reply_as_text() {
    let reply = Json::parse(
        r#"{"id":1,"ok":false,"result":{"steps":[{"ok":true,"result":{"detail":"opened Clock"}},
        {"ok":false,"error":{"code":"not_found","message":"no control is named \"Nap\"","hint":"the list has Alarm"}}],
        "failed_step":2,"after":{"app":"Clock","title":"Alarms","keyboard":false,"compact_text":"[s1:3] Text \"\u00fc \ud83d\ude42\"\n[s1:4] Button \"Add\"\n","others":["Chat"]}},
        "error":{"code":"not_found","sent":true},"elapsed_ms":12.5}"#,
    )
    .unwrap();
    assert_eq!(
        show(&reply),
        "1. done opened Clock\n2. FAILED not_found: no control is named \"Nap\"; the list has Alarm\n\
         Step 2 failed. Something was sent to the phone: look before you repeat it.\n\n\
         Clock · Alarms\n[s1:3] Text \"ü 🙂\"\n[s1:4] Button \"Add\"\nAlso on the screen: Chat\n"
    );
    let carried = Json::parse(
        r#"{"ok":true,"result":{"steps":[{"ok":true,"result":{"read":"Text \"Subtotal ₹400\"\nText \"Total ₹450\"","value":"Total ₹450","detail":""}}]}}"#,
    )
    .unwrap();
    assert_eq!(
        show(&carried),
        "1. done Text \"Subtotal ₹400\"\nText \"Total ₹450\"; carried on as \"Total ₹450\"\n"
    );
    let refused = Json::parse(
        r#"{"ok":false,"error":{"code":"locked","message":"the phone is locked","sent":false}}"#,
    )
    .unwrap();
    assert_eq!(
        show(&refused),
        "FAILED locked: the phone is locked\nNothing was sent to the phone.\n"
    );
    for broken in ["", "{", "[1,]", "{\"a\" 1}", "\"\\ud83d\"", "1 2"] {
        assert_eq!(Json::parse(broken), None, "{broken}");
    }
}
