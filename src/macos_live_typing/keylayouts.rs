//! The two keyboard layouts HexInput ships and types with, Strata
//! Markdown's (Mikhail Sannikov, MIT; THIRD_PARTY_NOTICES.md) with only the
//! `<keyboard>` element's id and name changed: `app/HexInput/layouts/
//! {HexRussian,HexEnglish}.keylayout`. [`keyboard_name`] reads the name
//! main.swift asks the client for, so the Set up action can refuse a bundle
//! whose layouts are not what its modes name. The tests hash every layout
//! section — each keyMapSet, the actions, the terminators, and the layouts
//! and modifier map around them — against the digests recorded from the
//! originals, so an accidental edit to what a key types is caught.

/// The name a `.keylayout` declares (`<keyboard … name="…">`), which is also
/// the file's name and what IMK locates the layout by; `None` when the file
/// declares no keyboard or no name.
pub(super) fn keyboard_name(xml: &str) -> Option<&str> {
    let open = xml.find("<keyboard ")?;
    let tag = xml.get(open + "<keyboard ".len()..xml[open..].find('>')? + open)?;
    let after = tag.split("name=\"").nth(1)?;
    let name = after.split('"').next()?;
    (!name.is_empty()).then_some(name)
}

/// One top-level section of a `.keylayout`, with the text that spells it.
#[cfg(test)]
struct Section {
    label: String,
    text: String,
}

/// The document's top-level sections, in order: layouts, modifierMap, each
/// keyMapSet (labelled by its id), actions, terminators. Tags are scanned by
/// hand: the files carry no CDATA, and comments sit outside every section.
#[cfg(test)]
fn sections(xml: &str) -> Vec<Section> {
    const NAMES: [&str; 5] = [
        "layouts",
        "modifierMap",
        "keyMapSet",
        "actions",
        "terminators",
    ];
    let mut sections = Vec::new();
    let mut rest = xml;
    let mut consumed = 0;
    let mut open: Option<(String, usize)> = None;
    let mut depth = 0usize;
    while let Some(start) = rest.find('<') {
        if rest[start..].starts_with("<!--") {
            let end = rest[start..]
                .find("-->")
                .map_or(rest.len(), |end| start + end + 3);
            consumed += end;
            rest = &rest[end..];
            continue;
        }
        let Some(end) = rest[start..].find('>') else {
            break;
        };
        let end = start + end + 1;
        let tag = &rest[start + 1..end - 1];
        let (name, body) = tag.split_once(char::is_whitespace).unwrap_or((tag, ""));
        let closing = name.starts_with('/');
        let self_closing = body.trim_end().ends_with('/');
        if !closing && open.is_none() && NAMES.contains(&name) {
            let label = if name == "keyMapSet" {
                let id = body
                    .split("id=\"")
                    .nth(1)
                    .and_then(|after| after.split('"').next())
                    .unwrap_or("");
                format!("keyMapSet {id}")
            } else {
                name.to_owned()
            };
            open = Some((label, consumed + start));
            depth = 0;
        }
        if open.is_some() {
            if closing {
                depth -= 1;
            } else if !self_closing {
                depth += 1;
            }
            if depth == 0 {
                let (label, at) = open.take().expect("a section is open");
                sections.push(Section {
                    label,
                    text: xml[at..consumed + end].to_owned(),
                });
            }
        }
        consumed += end;
        rest = &rest[end..];
    }
    sections
}

/// `section` as a sequence of tokens that ignores indentation and comment:
/// each tag with its attributes sorted by name, and each trimmed text node.
#[cfg(test)]
fn canonical(section: &str) -> String {
    let mut tokens = Vec::new();
    let mut rest = section;
    while let Some(start) = rest.find('<') {
        if rest[start..].starts_with("<!--") {
            let end = rest[start..]
                .find("-->")
                .map_or(rest.len(), |end| start + end + 3);
            rest = &rest[end..];
            continue;
        }
        let node = rest[..start].trim();
        if !node.is_empty() {
            tokens.push(format!("\"{node}"));
        }
        let Some(end) = rest[start..].find('>') else {
            break;
        };
        let end = start + end + 1;
        let tag = &rest[start + 1..end - 1];
        if let Some(name) = tag.strip_prefix('/') {
            tokens.push(format!("/{}", name.trim()));
        } else {
            let self_closing = tag.trim_end().ends_with('/');
            let body = tag.trim_end().trim_end_matches('/');
            let (name, attributes) = body.split_once(char::is_whitespace).unwrap_or((body, ""));
            let mut pairs: Vec<(&str, &str)> = Vec::new();
            let mut scan = attributes;
            while let Some(at) = scan.find('=') {
                let key = scan[..at].trim();
                let value = scan[at + 1..].trim_start();
                let value = value.strip_prefix('"').unwrap_or_default();
                let Some(close) = value.find('"') else { break };
                pairs.push((key, &value[..close]));
                scan = &value[close + 1..];
            }
            pairs.sort();
            let attributes = pairs
                .iter()
                .map(|(key, value)| format!("{key}={value}"))
                .collect::<Vec<_>>()
                .join(" ");
            tokens.push(format!(
                "{name}{}{}",
                if attributes.is_empty() { "" } else { " " },
                attributes
            ));
            if self_closing {
                tokens.last_mut().expect("a token was pushed").push('/');
            }
        }
        rest = &rest[end..];
    }
    let tail = rest.trim();
    if !tail.is_empty() {
        tokens.push(format!("\"{tail}"));
    }
    tokens.join("\n")
}

/// The SHA-256 of `text`, as lowercase hex.
#[cfg(test)]
fn digest(text: &str) -> String {
    use sha2::{Digest, Sha256};
    Sha256::digest(text.as_bytes())
        .iter()
        .map(|byte| format!("{byte:02x}"))
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    const ROOT: &str = env!("CARGO_MANIFEST_DIR");

    /// The digests of Strata Markdown 0.5.0's two layouts, recorded from
    /// the originals (`Russian — Strata Markdown.keylayout` and `English —
    /// Strata Markdown.keylayout`): every section exactly as shipped.
    const RUSSIAN: [(&str, &str); 6] = [
        (
            "layouts",
            "ccd0ef4b08f6a56e20aa82ebfb2d3e96616f4cd515cb51f4ef6a6ae7e5c96fdd",
        ),
        (
            "modifierMap",
            "dcf12c90e7998980cb5c00536a8f644b035a337881894d918a28f4d9575f1601",
        ),
        (
            "keyMapSet 16c",
            "c243c2d7c27e33968ea0853d45bcb5494e9d63e5df73383d043992b86c68367e",
        ),
        (
            "keyMapSet 994",
            "a995fdee9c17835fb8ab0add615e5a1b6055b37f6d654e05010e5c28b06c2d3c",
        ),
        (
            "actions",
            "0422a5e9d69aa1718691c1427ff55e39dc78e529b366c8704525614d5b31fa22",
        ),
        (
            "terminators",
            "9830bbc8fb8eb7e4704ddaae573f8fc6f4c15c9f7f03d508f02169ea47a899fb",
        ),
    ];
    const ENGLISH: [(&str, &str); 6] = [
        (
            "layouts",
            "ccd0ef4b08f6a56e20aa82ebfb2d3e96616f4cd515cb51f4ef6a6ae7e5c96fdd",
        ),
        (
            "modifierMap",
            "3213f5746fbf164dd51a64097db2c60ffa27c1c3947c571bb7a62165981326d4",
        ),
        (
            "keyMapSet 16c",
            "ac81d904235aca38c70053666f85106ebb19d60d726dfc8caf2fe8ff820ff538",
        ),
        (
            "keyMapSet 994",
            "c8e24fbb4c2e72bbe79795ea10b459099dfb46ddc57dd94a2c7526764e112c23",
        ),
        (
            "actions",
            "41b525ccaf4f673753cb21fe00eccef2648a7c138a71d262fb1cbcd46edba024",
        ),
        (
            "terminators",
            "163ae73d83c67fa829a2161047ae3bdf0e764ecf95fdcd8f3fcc30c6f2ee613a",
        ),
    ];

    fn read(name: &str) -> String {
        std::fs::read_to_string(format!("{ROOT}/app/HexInput/layouts/{name}"))
            .unwrap_or_else(|error| panic!("app/HexInput/layouts/{name}: {error}"))
    }

    /// Only the id and the name may differ from the originals: every key
    /// map, action, and terminator hashes as shipped.
    #[test]
    fn the_shipped_layouts_type_exactly_what_strata_markdown_does() {
        for (file, recorded) in [
            ("HexRussian.keylayout", &RUSSIAN),
            ("HexEnglish.keylayout", &ENGLISH),
        ] {
            let xml = read(file);
            let actual: Vec<(String, String)> = sections(&xml)
                .into_iter()
                .map(|section| (section.label, digest(&canonical(&section.text))))
                .collect();
            let expected: Vec<(String, String)> = recorded
                .iter()
                .map(|(label, digest)| ((*label).to_owned(), (*digest).to_owned()))
                .collect();
            assert_eq!(
                actual, expected,
                "{file} differs from Strata Markdown's layout"
            );
        }
    }

    #[test]
    fn the_keyboard_names_are_what_the_modes_ask_for() {
        for name in ["HexRussian", "HexEnglish"] {
            assert_eq!(
                keyboard_name(&read(&format!("{name}.keylayout"))),
                Some(name),
                "{name}.keylayout names its keyboard"
            );
        }
        assert_eq!(keyboard_name("<keyboard name=\"\" id=\"1\">"), None);
        assert_eq!(keyboard_name("<foo/>"), None);
        assert_eq!(keyboard_name("<keyboard id=\"1\">"), None);
    }

    fn digests(xml: &str) -> Vec<(String, String)> {
        sections(xml)
            .into_iter()
            .map(|section| (section.label, digest(&canonical(&section.text))))
            .collect()
    }

    /// The `ы` key of the Russian layout, as the file spells it.
    const YERY: &str = "<key code=\"1\" action=\"ы\"/>";

    #[test]
    fn a_changed_key_output_changes_its_section_digest() {
        let xml = read("HexRussian.keylayout");
        assert!(
            xml.contains(YERY),
            "the layout carries the key this test edits"
        );
        let edited = xml.replace(YERY, "<key code=\"1\" action=\"a\"/>");
        let (before, after) = (digests(&xml), digests(&edited));
        let changed: Vec<&str> = before
            .iter()
            .zip(&after)
            .filter(|(before, after)| before != after)
            .map(|(before, _)| before.0.as_str())
            .collect();
        assert_eq!(
            changed,
            ["keyMapSet 16c"],
            "only the key map the key is in changes"
        );
    }

    #[test]
    fn indentation_and_spacing_do_not_change_a_digest() {
        let xml = read("HexRussian.keylayout");
        assert!(xml.contains(YERY));
        let respaced = xml.replace(YERY, "<key code=\"1\"   action=\"ы\" />");
        assert_eq!(digests(&xml), digests(&respaced));
    }
}
