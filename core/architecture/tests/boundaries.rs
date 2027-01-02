#![forbid(unsafe_code)]
#![cfg_attr(
    test,
    allow(
        clippy::unwrap_used,
        clippy::expect_used,
        clippy::arithmetic_side_effects,
        clippy::indexing_slicing
    )
)]
mod support;
use std::collections::{BTreeMap, BTreeSet};
use support::*;
use unitcast_catalog::{Catalog, Vocabulary};

#[test]
fn module_graph() {
    let policy = module_policies();
    let actual = workspace_graph();
    assert_eq!(violations(&actual, &policy), Vec::<String>::new());
    assert!(violations(&policy, &policy).is_empty());
    for (module, extra) in [
        ("unitcast-policy", "unitcast-parser"),
        ("unitcast-policy", "unitcast-catalog"),
        ("unitcast-parser", "unitcast-rules"),
        ("unitcast-rules", "unitcast-catalog"),
        ("unitcast-parser", "androidx"),
        ("unitcast-parser", "rand"),
        ("unitcast-converter", "unitcast"),
        ("unitcast", "allocation-counter"),
    ] {
        let mut broken = policy.clone();
        broken.get_mut(module).unwrap().insert(extra.into());
        assert_eq!(
            violations(&broken, &policy),
            [format!("{module} -> {extra}")]
        );
    }
    for kind in ["normal", "dev", "build"] {
        let metadata = serde_json::json!({"packages":[{"name":"unitcast-parser","dependencies":[{"name":"unitcast-catalog","kind":kind,"target":"cfg(unix)"}]}]});
        let prefix = if kind == "dev" { "dev:" } else { "" };
        assert!(
            violations(&graph(&metadata), &policy)
                .contains(&format!("unitcast-parser -> {prefix}unitcast-catalog"))
        );
    }
    let mut broken = policy.clone();
    broken.insert("unexpected".into(), Default::default());
    assert_eq!(violations(&broken, &policy), ["unregistered unexpected"]);
    broken.remove("unexpected");
    broken.remove("unitcast-parser");
    assert_eq!(violations(&broken, &policy), ["missing unitcast-parser"]);
}

#[test]
fn no_rule_knowledge_or_environment_reads() {
    for broken in [
        "use unitcast_rules::rules;",
        "use unitcast_catalog as facts;",
        "std::fs::read_to_string(path)",
        "use std::{env, io};",
        "std::net::TcpStream::connect(url)",
        "jiff::Timestamp::now()",
        "use std::time::SystemTime as Clock;",
        "TimeZone::system()",
        "std::env::var(name)",
        "thread_local!{static NOW: u64 = 0;}",
        "static STATE: OnceLock<String> = OnceLock::new();",
        "use rand::thread_rng;",
        "android::locale()",
        "let z = jiff::tz::TimeZone::get(id);",
        "let x = include_str!(\"../../data/units/units.txt\");",
    ] {
        assert!(!parser_violations(broken).is_empty(), "{broken}");
    }
    for broken in [
        "crate::other::rule();",
        "use super::rules;",
        "use super::{other, this};",
        "let name: &CatalogUnit;",
        "let read: UnitReading;",
        "use unitcast_rules::*;",
    ] {
        assert!(rule_leak(broken), "{broken}");
    }
    assert!(!rule_leak(
        "pub(super) fn rule() -> Rule { Rule::new(\"in\", &[]) }"
    ));
    for package in ["parser", "rules"] {
        let files = sources(package, "src");
        assert!(!files.is_empty());
        for (path, source) in files {
            if !path.ends_with(".rs") {
                continue;
            }
            let problems = parser_violations(&source);
            assert!(problems.is_empty(), "{path}: {problems:?}");
            if package == "rules" && path != "rules/src/lib.rs" {
                assert!(!rule_leak(&source), "{path}");
                assert!(
                    source.trim_start().starts_with("//!"),
                    "undocumented rule {path}"
                );
            }
        }
        assert!(!sources(package, "tests").is_empty());
    }
}

/// A target chooses how a value is shown. Neither an expression nor its
/// evaluation can depend on one.
#[test]
fn a_target_stays_outside_expressions() {
    for broken in [
        "use unitcast_parser::{Node, Target};",
        "fn evaluate(tree: &unitcast_parser::Tree) {}",
        "use unitcast_parser::*;",
        "enum Expr { Number(u8), Convert(Box<Node>, Target) }",
        "enum Expr { Group(Box<Tree>) }",
    ] {
        assert!(names_target(broken), "{broken}");
    }
    assert!(!names_target("enum Expr { Number(u8) } // Target"));
    let evaluator = sources("evaluator", "src");
    assert!(!evaluator.is_empty());
    for (path, source) in evaluator {
        assert!(!path.ends_with(".rs") || !names_target(&source), "{path}");
    }
    let tree = &sources("parser", "src")["parser/src/tree.rs"];
    for name in ["enum Expr {", "struct Node {"] {
        let (_, rest) = tree.split_once(name).unwrap();
        let (body, _) = rest.split_once("\n}").unwrap();
        let body = format!("{name}{body}}}");
        assert!(!names_target(&body), "{body}");
    }
}

#[test]
fn no_word_branches() {
    for broken in [
        r#"if token.text == "per" {}"#,
        r#"if "per" != token.text {}"#,
        r#"match text { "at" => rate(), _ => () }"#,
        r#"match c { 'x' => multiply(), _ => () }"#,
        r#"if token.eq_ignore_ascii_case("per") {}"#,
        r#"if "per".eq(token) {}"#,
        r#"if ["at", "per"].contains(&token) {}"#,
        r#"let table = BTreeMap::from([("per", 1)]);"#,
        r#"if matches!(text,"per" | "at"){}"#,
        r##"if text.starts_with(r#"per"#) {}"##,
        r#"if c == '\u{78}' {}"#,
    ] {
        assert!(word_branch(broken).is_some(), "{broken}");
    }
    for valid in [
        "let signs = ['+', '('];",
        r#"if c == '+' || c == '\n' {}"#,
        r#"assert!(a <= b, "start after end")"#,
    ] {
        assert_eq!(word_branch(valid), None, "{valid}");
    }
    let mut found = vec![];
    for (path, source) in sources("parser", "src") {
        if path.ends_with(".rs")
            && let Some(branch) = word_branch(&source)
        {
            found.push((path, branch));
        }
    }
    assert!(found.is_empty(), "{found:?}");
}

fn invented() -> Vocabulary {
    Vocabulary {
        names: "zorkmid,zkm,Second,seconds,point,blip,blips,kiloblip,long blop,blip-second"
            .split(',')
            .map(String::from)
            .collect(),
        symbols: "bP,q,°Z,q/bP,in,$,m2"
            .split(',')
            .map(String::from)
            .collect(),
    }
}

#[test]
fn identifiers_comments_literals_and_data() {
    let filter = Forbidden::new(invented());
    for (code, word) in [
        ("let distanceInBlips = 1;", "Blips"),
        ("const BASE_ZKM: usize = 1;", "ZKM"),
        ("// one kiloblip", "kiloblip"),
        ("let x=\"100 zKm\";", "zKm"),
        ("/* 1 ZoRkMiD */", "ZoRkMiD"),
        ("let x=r#\"1 long blop\"#;", "long blop"),
        ("let longBlop=1;", "long Blop"),
        ("let blipSecond=1;", "blip Second"),
        ("let request=\"5 bP\";", "bP"),
        ("// 240 bP/x", "bP"),
        ("let x=\"7 m2\";", "m2"),
        ("let x=\"20 °Z\";", "° Z"),
        ("let x=\"5 q\";", "q"),
        ("let x=\"second\";", "second"),
        ("let x=\"3 seconds\";", "seconds"),
        ("let x=\"one point\";", "point"),
        ("let sign='$';", "$"),
        ("let s=\"$5\";", "$"),
        ("let s=\"\\u{24}\";", "$"),
        ("// 1 point + 2 seconds", "point"),
        ("// 1 point + 2 seconds", "seconds"),
        ("// 10 big flubs / (second * point)", "point"),
        ("// 10 big flubs / (second * point)", "second"),
        ("// flubs per second", "second"),
        ("// 10 flubs/second", "second"),
        ("// 60/second", "second"),
        ("// (2 + 3) seconds", "seconds"),
        ("// ((2 + 3) * 4) seconds", "seconds"),
        ("// a 3-second span", "second"),
        ("/* It takes 3\n * seconds. */", "seconds"),
    ] {
        assert!(
            filter.source(code).contains(word),
            "{code} should catch {word}"
        );
    }
    for valid in [
        "let long: i64=1; // blop",
        "let bP=1; // BP and bp",
        "let p=\"%q\"; // q",
        "let second=pair.second; // the second point",
        "let x=\"5 flub in 3 in\"; // in",
        "let s=format!(\"{count} {second} {another:?}\");",
        "// The second operand, at this point.",
        "// the order of point/second does not matter",
        "/* Has 2 operands.\n * The second is a point. */",
        "// 1. second point",
        "// 2 operands; the second one / the first one",
        "// see parse(text) second",
    ] {
        assert!(filter.source(valid).is_empty(), "{valid}");
    }
    assert_eq!(
        filter.text("8 blips\n3 seconds\n5 bP"),
        BTreeSet::from(["blips".into(), "seconds".into(), "bP".into()])
    );
}

fn missing_vocabularies<'a>(
    modules: &[&'a str],
    providers: &BTreeMap<&str, Vocabulary>,
) -> Vec<&'a str> {
    modules
        .iter()
        .copied()
        .filter(|module| {
            providers
                .get(module)
                .is_none_or(|v| v.names.is_empty() && v.symbols.is_empty())
        })
        .collect()
}

#[test]
fn every_table_contributes() {
    let catalog = Catalog::load().unwrap();
    let providers = catalog.vocabularies().unwrap();
    let modules = ["units", "language"];
    assert_eq!(
        providers.keys().copied().collect::<Vec<_>>(),
        ["language", "units"]
    );
    for module in modules {
        assert!(!sources("data", module).is_empty());
    }
    assert!(missing_vocabularies(&modules, &providers).is_empty());
    let fixture = BTreeMap::from([
        ("units", invented()),
        ("language/invented", invented()),
        (
            "language/silent",
            Vocabulary {
                names: BTreeSet::new(),
                symbols: BTreeSet::new(),
            },
        ),
    ]);
    assert_eq!(
        missing_vocabularies(
            &[
                "units",
                "language/invented",
                "language/silent",
                "language/missing"
            ],
            &fixture
        ),
        ["language/silent", "language/missing"]
    );
}

#[test]
fn data_vocabularies() {
    let catalog = Catalog::load().unwrap();
    let vocab = catalog.vocabulary().unwrap();
    assert!(catalog.units.iter().all(|u| vocab.names.contains(&u.id)));
    assert!(!vocab.names.is_empty() && !vocab.symbols.is_empty());
    let filter = Forbidden::new(vocab);
    for (query, words) in [
        ("100 swiss francs", "swiss francs"),
        ("1 long ton in short tons", "long ton,short tons"),
        ("491.67 Rankine in C", "Rankine"),
        ("0.5 bitcoin", "bitcoin"),
        ("1 btc / 1 eth", "btc,eth"),
        ("1 eth in gwei", "eth,gwei"),
        ("500 poundals in lbf", "poundals,lbf"),
        ("90 deg in gradians", "deg,gradians"),
        ("1 arcsec in mas", "arcsec,mas"),
        ("1 millennium in seconds", "millennium"),
        ("10 cun in chi", "cun,chi"),
        ("7 stremmata in m2", "stremmata,m2"),
        ("511 keV in MeV", "keV,MeV"),
        ("20 bucks + 20 quid", "bucks,quid"),
    ] {
        for hits in [
            filter.source(&format!("let q={query:?};")),
            filter.source(&format!("// {query}")),
            filter.text(query),
        ] {
            for spelling in words.split(',') {
                assert!(
                    hits.contains(spelling),
                    "{query} missing {spelling} in {hits:?}"
                );
            }
        }
    }
    for name in ["std", "Item", "rev", "rem", "dyn"] {
        assert!(
            filter.source(&format!("let r#{name} = 1;")).contains(name),
            "{name}"
        );
        assert!(
            filter
                .source(&format!("let token = {name:?};"))
                .contains(name),
            "{name}"
        );
    }
    for literal in ["USD", "kelvin", "$", "mile/hour"] {
        assert!(
            filter
                .literals(&format!("let q = {literal:?};"))
                .contains(literal)
        );
    }
    assert!(
        filter
            .literals("/* 5 km + 3 km is 8 km. */ let s=\"no such time of day\"; // km")
            .is_empty()
    );
}

fn scan(
    files: BTreeMap<String, String>,
    parser: bool,
    filter: &Forbidden,
) -> BTreeMap<String, BTreeSet<String>> {
    let mut found = BTreeMap::new();
    for (path, source) in files {
        let hits = if path.ends_with(".rs") {
            if parser {
                filter.source(&source)
            } else {
                filter.literals(&source)
            }
        } else if parser {
            filter.text(&source)
        } else {
            continue;
        };
        if !hits.is_empty() {
            found.insert(path, hits);
        }
    }
    found
}

#[test]
fn sources_are_unit_agnostic() {
    let filter = Forbidden::new(Catalog::load().unwrap().vocabulary().unwrap());
    let fixture = BTreeMap::from([
        (
            "rules/tests/a/rule.rs".into(),
            r#"let request = "8 oz to liters";"#.into(),
        ),
        (
            "rules/tests/b/rule.rs".into(),
            r#"let request = "8 blips in blops";"#.into(),
        ),
        ("rules/tests/requests.txt".into(), "8 oz\n5 kg".into()),
    ]);
    assert_eq!(
        scan(fixture, true, &filter),
        BTreeMap::from([
            (
                "rules/tests/a/rule.rs".into(),
                BTreeSet::from(["oz".into(), "liters".into()])
            ),
            (
                "rules/tests/requests.txt".into(),
                BTreeSet::from(["oz".into(), "kg".into()])
            ),
        ])
    );
    let mut found = BTreeMap::new();
    for (module, _) in workspace_graph() {
        let folder = folder_of(&module);
        if folder == "catalog" {
            continue;
        }
        let parser = matches!(folder, "parser" | "rules");
        let mut files = sources(folder, "src");
        if parser {
            files.extend(sources(folder, "tests"));
            files.extend(sources(folder, "data"));
        }
        found.extend(scan(files, parser, &filter));
    }
    assert!(found.is_empty(), "{found:#?}");
}

#[test]
fn android_literals_use_no_unit_or_currency_names() {
    let filter = Forbidden::new(Catalog::load().unwrap().vocabulary().unwrap());
    for name in ["USD", "kelvin", "$", "mile/hour"] {
        assert_eq!(
            filter.kotlin_literals(&format!("val x = \"{name}\" // not a comment in the value")),
            BTreeSet::from([name.into()])
        );
    }
    assert_eq!(
        filter.kotlin_literals(r#"if (text.startsWith('$')) return"#),
        BTreeSet::from(["$".into()])
    );
    assert!(
        filter
            .kotlin_literals(
                r#"
        /** 5 km + 3 km is 8 km. */ val sum = 8 // "USD"
        error("no such time of day")
        val hint = "$number ${symbol}"
    "#
            )
            .is_empty()
    );

    let files = android_sources();
    for module in ["app/", "rates/", "bindings/"] {
        assert!(
            files.keys().any(|path| path.starts_with(module)),
            "{module}"
        );
    }
    let mut found = BTreeMap::new();
    for (path, code) in files {
        let mut hits = filter.kotlin_literals(&code);
        // Name of the file for user settings.
        hits.remove("user");
        if !hits.is_empty() {
            found.insert(path, hits);
        }
    }
    assert!(found.is_empty(), "{found:#?}");
}
