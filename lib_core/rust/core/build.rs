use prost::Message;
use std::{env, fs, path::PathBuf};

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let input = env::var_os("KERYNEX_DESCRIPTOR")
        .map(PathBuf::from)
        .unwrap_or_else(|| PathBuf::from("../../../protocol/build/rust/kerynex.bin"));
    println!("cargo:rerun-if-env-changed=KERYNEX_DESCRIPTOR");
    println!("cargo:rerun-if-changed={}", input.display());
    let mut files = prost_types::FileDescriptorSet::decode(fs::read(input)?.as_slice())?;
    files
        .file
        .retain(|f| matches!(f.package(), "api.v1" | "shared.v1"));
    let mut methods = String::from("fn method(path: &str, data: &[u8], reply: bool) -> anyhow::Result<()> {\n match (path, reply) {\n");
    for file in &files.file {
        for service in &file.service {
            for method in &service.method {
                for (reply, ty) in [(false, method.input_type()), (true, method.output_type())] {
                    let ty = ty
                        .trim_start_matches('.')
                        .replace('.', "::")
                        .replace("URL", "Url");
                    methods.push_str(&format!(
                        "(\"/{}.{}/{}\", {}) => {{ wire::{}::decode(data)?; }},\n",
                        file.package(),
                        service.name(),
                        method.name(),
                        reply,
                        ty
                    ));
                }
            }
        }
    }
    methods.push_str("_ => anyhow::bail!(\"unknown_method\"),\n}\n Ok(())\n}");
    fs::write(
        PathBuf::from(env::var_os("OUT_DIR").unwrap()).join("methods.rs"),
        methods,
    )?;
    prost_build::Config::new()
        .include_file("wire.rs")
        .compile_fds(files)?;
    Ok(())
}
