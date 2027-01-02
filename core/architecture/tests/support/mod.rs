use serde_json::Value;
use std::{
    collections::{BTreeMap, BTreeSet},
    fs,
    path::Path,
    process::Command,
};
mod syntax;
mod vocabulary;
pub use syntax::{names_target, parser_violations, rule_leak, word_branch};
pub use vocabulary::Forbidden;

type Graph = BTreeMap<String, BTreeSet<String>>;

/// Explicit allow-list for every dependency kind. Cargo's package declarations
/// include test, build, optional and target-specific dependencies too.
pub fn module_policies() -> Graph {
    let mut policies = Graph::new();
    let mut allow = |name: &str, deps: &[&str]| {
        policies.insert(
            name.to_owned(),
            deps.iter().map(|s| s.to_string()).collect(),
        );
    };
    allow(
        "unitcast-number",
        &["num-bigint", "num-integer", "num-rational", "num-traits"],
    );
    allow("unitcast-history", &[]);
    allow("unitcast-policy", &[]);
    allow(
        "unitcast-parser",
        &[
            "unitcast-number",
            "unitcast-policy",
            "unicode-normalization",
            "jiff",
        ],
    );
    allow(
        "unitcast-rules",
        &["unitcast-parser", "unitcast-number", "jiff"],
    );
    allow(
        "unitcast-catalog",
        &[
            "unitcast-number",
            "unitcast-policy",
            "unitcast-parser",
            "unicode-normalization",
            "jiff",
            "jiff-tzdb",
        ],
    );
    allow(
        "unitcast-evaluator",
        &[
            "unitcast-number",
            "unitcast-parser",
            "unitcast-catalog",
            "jiff",
        ],
    );
    allow(
        "unitcast-converter",
        &["unitcast-number", "unitcast-parser", "unitcast-catalog"],
    );
    allow(
        "unitcast",
        &[
            "unitcast-catalog",
            "unitcast-converter",
            "unitcast-evaluator",
            "unitcast-history",
            "unitcast-number",
            "unitcast-parser",
            "unitcast-rules",
            "jiff",
            "serde_json",
            "dev:allocation-counter",
            "dev:unicode-normalization",
        ],
    );
    allow("unitcast-replay", &["unitcast", "serde", "serde_json"]);
    allow("unitcast-bindings", &["unitcast", "jiff", "uniffi"]);
    allow(
        "unitcast-architecture",
        &[
            "dev:unitcast-catalog",
            "dev:proc-macro2",
            "dev:syn",
            "dev:regex",
            "dev:serde_json",
        ],
    );
    policies
}

pub fn graph(json: &Value) -> Graph {
    json["packages"]
        .as_array()
        .unwrap()
        .iter()
        .map(|package| {
            let name = package["name"].as_str().unwrap();
            let dependencies = package["dependencies"]
                .as_array()
                .unwrap()
                .iter()
                .map(|dep| {
                    let id = dep["name"].as_str().unwrap();
                    if dep["kind"] == "dev" {
                        format!("dev:{id}")
                    } else {
                        id.to_owned()
                    }
                })
                .collect();
            (name.to_owned(), dependencies)
        })
        .collect()
}

pub fn workspace_graph() -> Graph {
    let result = Command::new(env!("CARGO"))
        .args(["metadata", "--no-deps", "--frozen", "--format-version", "1"])
        .output()
        .unwrap();
    assert!(
        result.status.success(),
        "{}",
        String::from_utf8_lossy(&result.stderr)
    );
    let metadata: Value = serde_json::from_slice(&result.stdout).unwrap();
    let graph = graph(&metadata);
    for package in metadata["packages"].as_array().unwrap() {
        let name = package["name"].as_str().unwrap();
        let folder = folder_of(name);
        let manifest = Path::new(package["manifest_path"].as_str().unwrap());
        assert_eq!(manifest.parent().unwrap().file_name().unwrap(), folder);
    }
    graph
}

pub fn folder_of(name: &str) -> &str {
    name.strip_prefix("unitcast-").unwrap_or("engine")
}

pub fn violations(actual: &Graph, policy: &Graph) -> Vec<String> {
    let mut out = vec![];
    for (package, dependencies) in actual {
        if let Some(allowed) = policy.get(package) {
            for dep in dependencies.difference(allowed) {
                out.push(format!("{package} -> {dep}"));
            }
        } else {
            out.push(format!("unregistered {package}"));
        }
    }
    for missing in policy.keys().filter(|p| !actual.contains_key(*p)) {
        out.push(format!("missing {missing}"));
    }
    out
}

pub fn sources(package: &str, folder: &str) -> BTreeMap<String, String> {
    let root = Path::new(env!("CARGO_MANIFEST_DIR")).parent().unwrap();
    files_below(root, root.join(package).join(folder), |_| true)
}

/// Look at production source sets and the checked-in generated bindings.
/// A new Android module is included without having to list its path.
pub fn android_sources() -> BTreeMap<String, String> {
    let root = Path::new(env!("CARGO_MANIFEST_DIR")).join("../../android");
    let mut files = BTreeMap::new();
    for entry in fs::read_dir(&root).unwrap() {
        let module = entry.unwrap().path();
        if module.join("build.gradle.kts").is_file() {
            for folder in ["src/main", "generated"] {
                files.extend(files_below(&root, module.join(folder), |path| {
                    path.extension().is_some_and(|ext| ext == "kt")
                }));
            }
        }
    }
    files
}

fn files_below(
    root: &Path,
    start: std::path::PathBuf,
    include: fn(&Path) -> bool,
) -> BTreeMap<String, String> {
    let mut pending = vec![start];
    let mut files = BTreeMap::new();
    while let Some(dir) = pending.pop() {
        if !dir.exists() {
            continue;
        }
        for entry in fs::read_dir(dir).unwrap() {
            let path = entry.unwrap().path();
            if path.is_dir() {
                pending.push(path);
            } else if include(&path) {
                let relative = path
                    .strip_prefix(root)
                    .unwrap()
                    .to_str()
                    .unwrap()
                    .replace('\\', "/");
                files.insert(relative, fs::read_to_string(path).unwrap());
            }
        }
    }
    files
}
