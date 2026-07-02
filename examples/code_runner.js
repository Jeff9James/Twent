/* METADATA
{
  name: code_runner
  description: { zh: "manycodecapability，supportJavaScript、Python、Ruby、Go、Rust、CandC++script。cancodestringorexternalfile，used forfasttest、autoscriptand。", en: "Multi-language code execution. Supports running JavaScript, Python, Ruby, Go, Rust, C and C++ scripts. You can execute code strings directly or run external files, useful for quick tests, automation, and demos." }
  enabledByDefault: true
  
  // Multiple tools in this package
  tools: [
    {
      name: run_javascript_es5
      description: { zh: "custom JavaScript (ES5) script。will console.log outputwithandfinalbackvalue。", en: "Run custom JavaScript (ES5). Captures console.log output and the final return value." }
      // This tool takes parameters
      parameters: [
        {
          name: script
          description: { zh: "want JavaScript scriptcontent", en: "JavaScript script content to execute." }
          type: string
          required: true
        }
      ]
    },
    {
      name: run_javascript_file
      description: { zh: " JavaScript (ES5) file。will console.log outputwithandfinalbackvalue。", en: "Run a JavaScript (ES5) file. Captures console.log output and the final return value." }
      parameters: [
        {
          name: file_path
          description: { zh: "JavaScript file path", en: "Path to the JavaScript file." }
          type: string
          required: true
        }
      ]
    },
    {
      name: install_python_packages
      description: { zh: "inenvironment(~/.code_runner/py)mediuminstall Python （using pip）", en: "Install Python packages in the persistent virtual environment (~/.code_runner/py) using pip." }
      parameters: [
        {
          name: packages
          description: { zh: "wantinstall（ | ），e.g. numpy|pydantic==2.*", en: "Package names to install, separated by | (e.g. numpy|pydantic==2.*)." }
          type: string
          required: true
        },
        {
          name: upgrade
          description: { zh: "yesnoupgradeinstalled，etc.at pip -U", en: "Whether to upgrade already installed packages (equivalent to pip -U)." }
          type: boolean
          required: false
        }
      ]
    },
    {
      name: run_python
      description: { zh: "custom Python script。will print functionoutput。", en: "Run custom Python scripts. Captures output from print()." }
      parameters: [
        {
          name: script
          description: { zh: "want Python scriptcontent", en: "Python script content to execute." }
          type: string
          required: true
        },
        {
          name: python_flags
          description: { zh: "Python understandoptions，defaults tonull。cancustome.g. -O（）、-u（none）etc.", en: "Python interpreter flags (default: empty). Examples: -O (optimize), -u (unbuffered)." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_python_file
      description: { zh: " Python file。will print functionoutput。", en: "Run a Python file. Captures output from print()." }
      parameters: [
        {
          name: file_path
          description: { zh: "Python file path", en: "Path to the Python file." }
          type: string
          required: true
        },
        {
          name: python_flags
          description: { zh: "Python understandoptions，defaults tonull。cancustome.g. -O（）、-u（none）etc.", en: "Python interpreter flags (default: empty). Examples: -O (optimize), -u (unbuffered)." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_ruby
      description: { zh: "custom Ruby script", en: "Run custom Ruby scripts." }
      parameters: [
        {
          name: script
          description: { zh: "want Ruby scriptcontent", en: "Ruby script content to execute." }
          type: string
          required: true
        },
        {
          name: ruby_flags
          description: { zh: "Ruby understandoptions，defaults tonull。cancustome.g. --jit（JIT compile）etc.", en: "Ruby interpreter flags (default: empty). Example: --jit." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_ruby_file
      description: { zh: " Ruby file", en: "Run a Ruby file." }
      parameters: [
        {
          name: file_path
          description: { zh: "Ruby file path", en: "Path to the Ruby file." }
          type: string
          required: true
        },
        {
          name: ruby_flags
          description: { zh: "Ruby understandoptions，defaults tonull。cancustome.g. --jit（JIT compile）etc.", en: "Ruby interpreter flags (default: empty). Example: --jit." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_go
      description: { zh: "custom Go code", en: "Run custom Go code." }
      parameters: [
        {
          name: script
          description: { zh: "want Go codecontent", en: "Go source code to execute." }
          type: string
          required: true
        },
        {
          name: build_flags
          description: { zh: "Go compileoptions，defaults tonull。cancustome.g. -ldflags='-s -w'（smallinto）etc.", en: "Go build flags (default: empty). Example: -ldflags='-s -w' (reduce binary size)." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_go_file
      description: { zh: " Go file", en: "Run a Go file." }
      parameters: [
        {
          name: file_path
          description: { zh: "Go file path", en: "Path to the Go file." }
          type: string
          required: true
        },
        {
          name: build_flags
          description: { zh: "Go compileoptions，defaults tonull。cancustome.g. -ldflags='-s -w'（smallinto）etc.", en: "Go build flags (default: empty). Example: -ldflags='-s -w' (reduce binary size)." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_rust
      description: { zh: "custom Rust code", en: "Run custom Rust code." }
      parameters: [
        {
          name: script
          description: { zh: "want Rust codecontent", en: "Rust source code to execute." }
          type: string
          required: true
        },
        {
          name: cargo_flags
          description: { zh: "Cargo buildoptions，defaults to --release。cancustome.g. nullstring（debugmode）、--release --features xxx etc.", en: "Cargo build flags (default: --release). Examples: empty string (debug), --release --features xxx." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_rust_file
      description: { zh: " Rust file", en: "Run a Rust file." }
      parameters: [
        {
          name: file_path
          description: { zh: "Rust file path", en: "Path to the Rust file." }
          type: string
          required: true
        },
        {
          name: cargo_flags
          description: { zh: "Cargo buildoptions，defaults to --release。cancustome.g. nullstring（debugmode）、--release --features xxx etc.", en: "Cargo build flags (default: --release). Examples: empty string (debug), --release --features xxx." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_c
      description: { zh: "custom C code", en: "Run custom C code." }
      parameters: [
        {
          name: script
          description: { zh: "want C codecontent", en: "C source code to execute." }
          type: string
          required: true
        },
        {
          name: compile_flags
          description: { zh: "compileoptions，defaults to -O3 -march=native -fopenmp。cancustome.g. -O2、-O0 -g etc.", en: "Compile flags (default: -O3 -march=native -fopenmp). Examples: -O2, -O0 -g." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_c_file
      description: { zh: " C file", en: "Run a C file." }
      parameters: [
        {
          name: file_path
          description: { zh: "C file path", en: "Path to the C file." }
          type: string
          required: true
        },
        {
          name: compile_flags
          description: { zh: "compileoptions，defaults to -O3 -march=native -fopenmp。cancustome.g. -O2、-O0 -g etc.", en: "Compile flags (default: -O3 -march=native -fopenmp). Examples: -O2, -O0 -g." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_cpp
      description: { zh: "custom C++ code", en: "Run custom C++ code." }
      parameters: [
        {
          name: script
          description: { zh: "want C++ codecontent", en: "C++ source code to execute." }
          type: string
          required: true
        },
        {
          name: compile_flags
          description: { zh: "compileoptions，defaults to -O3 -march=native -fopenmp。cancustome.g. -O2、-O0 -g etc.", en: "Compile flags (default: -O3 -march=native -fopenmp). Examples: -O2, -O0 -g." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_cpp_file
      description: { zh: " C++ file", en: "Run a C++ file." }
      parameters: [
        {
          name: file_path
          description: { zh: "C++ file path", en: "Path to the C++ file." }
          type: string
          required: true
        },
        {
          name: compile_flags
          description: { zh: "compileoptions，defaults to -O3 -march=native -fopenmp。cancustome.g. -O2、-O0 -g etc.", en: "Compile flags (default: -O3 -march=native -fopenmp). Examples: -O2, -O0 -g." }
          type: string
          required: false
        }
      ]
    }
  ]
}
*/
const codeRunner = (function () {
    const CARGO_MIRROR_ENV = '';
    // Helper function to execute a terminal command using the new session-based API
    async function executeTerminalCommand(command, timeoutMs) {
        // Use a consistent session name to allow for session reuse
        const session = await Tools.System.terminal.create("code_runner_session");
        return await Tools.System.terminal.exec(session.sessionId, command);
    }
    // Ensure a persistent Python venv under ~/.code_runner/py and return python/pip paths
    async function ensurePersistentVenv() {
        const venvDir = "~/.code_runner/py";
        const pythonBin = `${venvDir}/bin/python`;
        const pipBin = `${venvDir}/bin/pip`;
        const exists = await executeTerminalCommand(`[ -x ${pythonBin} ] && echo OK || echo NO`);
        if (exists.output.includes("OK")) {
            return { pythonBin, pipBin };
        }
        const setup = await executeTerminalCommand(`python3 -m venv ${venvDir}`);
        if (setup.exitCode !== 0 || hasError(setup.output)) {
            throw new Error(`create venv failed：\n${setup.output}`);
        }
        return { pythonBin, pipBin };
    }
    // Install Python packages into the persistent venv using pip
    async function install_python_packages(params) {
        const raw = (params.packages || "").trim();
        const pkgs = raw
            .split("|")
            .map(s => s.trim())
            .filter(s => s.length > 0);
        if (!pkgs.length)
            throw new Error("wantinstalllist（ | ）packages");
        const upgradeFlag = params.upgrade ? "-U" : "";
        const { pythonBin } = await ensurePersistentVenv();
        // Fallback: use python -m pip to avoid missing pip executable shims
        const r2 = await executeTerminalCommand(`${pythonBin} -m pip install ${upgradeFlag} ${pkgs.join(" ")}`.trim());
        if (r2.exitCode !== 0 || hasError(r2.output)) {
            throw new Error(`installdependentfailed：\n${r2.output}`);
        }
        return `Installed with pip:\n${r2.output}`.trim();
    }
    // Helper function to safely escape strings for shell commands
    function escapeForShell(str) {
        return str.replace(/'/g, "'\\''");
    }
    // Helper function to execute JavaScript code and capture logs/return value
    async function executeJavaScript(script) {
        const logs = [];
        // Create a proxy for the console object
        const consoleProxy = {
            log: (...args) => {
                const formattedArgs = args.map(arg => {
                    if (arg === null)
                        return 'null';
                    if (arg === undefined)
                        return 'undefined';
                    if (typeof arg === 'object') {
                        try {
                            return JSON.stringify(arg, null, 2);
                        }
                        catch (e) {
                            return arg.toString();
                        }
                    }
                    return arg.toString();
                });
                logs.push(formattedArgs.join(' '));
            },
            warn: (...args) => {
                const formattedArgs = args.map(arg => {
                    if (arg === null)
                        return 'null';
                    if (arg === undefined)
                        return 'undefined';
                    if (typeof arg === 'object') {
                        try {
                            return JSON.stringify(arg, null, 2);
                        }
                        catch (e) {
                            return arg.toString();
                        }
                    }
                    return arg.toString();
                });
                logs.push(`WARN: ${formattedArgs.join(' ')}`);
            },
            error: (...args) => {
                const formattedArgs = args.map(arg => {
                    if (arg === null)
                        return 'null';
                    if (arg === undefined)
                        return 'undefined';
                    if (typeof arg === 'object') {
                        try {
                            return JSON.stringify(arg, null, 2);
                        }
                        catch (e) {
                            return arg.toString();
                        }
                    }
                    return arg.toString();
                });
                logs.push(`ERROR: ${formattedArgs.join(' ')}`);
            },
        };
        try {
            // Use the Function constructor to create a new function in the global scope.
            // Pass the console proxy to it. This is safer than eval.
            const func = new Function('console', `
        // Wrap in an IIFE to handle return statements properly and avoid variable leakage.
        return (function(){
          "use strict";
          ${script}
        })();
      `);
            const returnValue = func(consoleProxy);
            let output = logs.join('\n');
            if (returnValue !== undefined) {
                if (output) {
                    output += '\n';
                }
                let formattedReturnValue;
                if (returnValue === null) {
                    formattedReturnValue = 'null';
                }
                else if (typeof returnValue === 'object') {
                    try {
                        formattedReturnValue = JSON.stringify(returnValue, null, 2);
                    }
                    catch (e) {
                        formattedReturnValue = returnValue.toString();
                    }
                }
                else {
                    formattedReturnValue = returnValue.toString();
                }
                output += `Return value: ${formattedReturnValue}`;
            }
            return output || "(No output from console.log or return value)";
        }
        catch (e) {
            const errorOutput = logs.join('\n');
            if (errorOutput) {
                throw new Error(`Script execution failed: ${e.message}\n\nLogs before error:\n${errorOutput}`);
            }
            else {
                throw new Error(`Script execution failed: ${e.message}`);
            }
        }
    }
    // Helper function to check for errors in command output when exit code is unreliable
    function hasError(output) {
        const errorPatterns = [
            "command not found",
            "No such file or directory",
            "error:",
            "Error:",
            "failed",
            "Failed",
            "unable",
            "Unable"
        ];
        const lowercasedOutput = output.toLowerCase();
        return errorPatterns.some(pattern => lowercasedOutput.includes(pattern));
    }
    async function main() {
        // Ensure /tmp exists
        await executeTerminalCommand("mkdir -p /tmp");
        const results = {
            javascript: await testJavaScript(),
            python: await testPython(),
            ruby: await testRuby(),
            go: await testGo(),
            rust: await testRust(),
            c: await testC(),
            cpp: await testCpp()
        };
        // Format results for display
        let summary = "codefeaturetestresult：\n";
        for (const [lang, result] of Object.entries(results)) {
            summary += `${lang}: ${result.success ? '✅ success' : '❌ failed'} - ${result.message}\n`;
        }
        return summary;
    }
    async function testJavaScript() {
        try {
            const script = "console.log('JavaScript normal'); const testVar = 42; return 'testvalue: ' + testVar;";
            const result = await executeJavaScript(script);
            const expectedOutput = `JavaScript normal\nReturn value: "testvalue: 42"`;
            if (result !== expectedOutput) {
                return { success: false, message: `JavaScripttestfailed:  "${expectedOutput}", actually "${result}"` };
            }
            return { success: true, message: "JavaScripttestsuccess" };
        }
        catch (error) {
            return { success: false, message: `JavaScripttestfailed: ${error.message}` };
        }
    }
    async function testPython() {
        try {
            // checkPythonyesnoavailable
            const pythonCheckResult = await executeTerminalCommand("python3 --version");
            if (pythonCheckResult.exitCode !== 0 || hasError(pythonCheckResult.output)) {
                return { success: false, message: "Pythonunavailable，correctinstalledPython" };
            }
            const script = "print('Pythonnormal')";
            const tempPyFile = "/tmp/test_python.py";
            await executeTerminalCommand(`cat <<'EOF' > ${tempPyFile}\n${script}\nEOF`);
            const runResult = await executeTerminalCommand(`python3 ${tempPyFile}`);
            await executeTerminalCommand(`rm -f ${tempPyFile}`);
            if (runResult.exitCode !== 0 || hasError(runResult.output) || !runResult.output.includes("Pythonnormal")) {
                return { success: false, message: `Pythontestfailed: ${runResult.output}` };
            }
            return { success: true, message: "Pythontestsuccess" };
        }
        catch (error) {
            return { success: false, message: `Pythontestfailed: ${error.message}` };
        }
    }
    async function testRuby() {
        try {
            // checkRubyyesnoavailable
            const rubyCheckResult = await executeTerminalCommand("ruby --version");
            if (rubyCheckResult.exitCode !== 0 || hasError(rubyCheckResult.output)) {
                return { success: false, message: "Rubyunavailable，correctinstalledRuby" };
            }
            const script = "puts 'Rubynormal'";
            const tempRbFile = "/tmp/test_ruby.rb";
            await executeTerminalCommand(`cat <<'EOF' > ${tempRbFile}\n${script}\nEOF`);
            const runResult = await executeTerminalCommand(`ruby ${tempRbFile}`);
            await executeTerminalCommand(`rm -f ${tempRbFile}`);
            if (runResult.exitCode !== 0 || hasError(runResult.output) || !runResult.output.includes("Rubynormal")) {
                return { success: false, message: `Rubytestfailed: ${runResult.output}` };
            }
            return { success: true, message: "Rubytestsuccess" };
        }
        catch (error) {
            return { success: false, message: `Rubytestfailed: ${error.message}` };
        }
    }
    async function testGo() {
        try {
            // checkGoyesnoavailable
            const goCheckResult = await executeTerminalCommand("go version");
            if (goCheckResult.exitCode !== 0 || hasError(goCheckResult.output)) {
                return { success: false, message: "Gounavailable，correctinstalledGo" };
            }
            const script = `
package main
import "fmt"
func main() {
  fmt.Println("Gonormal")
}`;
            const tempGoDir = "/tmp/test_go_project";
            const tempGoFile = `${tempGoDir}/main.go`;
            const tempGoExec = `${tempGoDir}/main`;
            await executeTerminalCommand(`mkdir -p ${tempGoDir}`);
            await executeTerminalCommand(`cat <<'EOF' > ${tempGoFile}\n${script}\nEOF`);
            const compileResult = await executeTerminalCommand(`cd ${tempGoDir} && go build -o main main.go`);
            if (compileResult.exitCode !== 0 || hasError(compileResult.output)) {
                await executeTerminalCommand(`rm -rf ${tempGoDir}`);
                return { success: false, message: `Go compilefailed: ${compileResult.output}` };
            }
            const runResult = await executeTerminalCommand(tempGoExec);
            await executeTerminalCommand(`rm -rf ${tempGoDir}`);
            if (runResult.exitCode !== 0 || hasError(runResult.output) || !runResult.output.includes("Gonormal")) {
                return { success: false, message: `Go failed: ${runResult.output}` };
            }
            return { success: true, message: "Gotestsuccess" };
        }
        catch (error) {
            return { success: false, message: `Gotestfailed: ${error.message}` };
        }
    }
    async function ensureRustConfigured() {
        let rustCheckResult = await executeTerminalCommand("cd /tmp && rustc --version");
        if (rustCheckResult.exitCode === 0 && !hasError(rustCheckResult.output)) {
            return { success: true, message: "Rustenvironmentalreadyconfiguration" };
        }
        if (rustCheckResult.output.includes("no default is configured")) {
            const setupResult = await executeTerminalCommand('rustup default stable');
            if (setupResult.exitCode !== 0 || hasError(setupResult.output)) {
                return { success: false, message: ` 'rustup default stable' failed: ${setupResult.output}` };
            }
            rustCheckResult = await executeTerminalCommand("cd /tmp && rustc --version");
            if (rustCheckResult.exitCode === 0 && !hasError(rustCheckResult.output)) {
                return { success: true, message: "Rustenvironmentalreadyautoconfiguration" };
            }
        }
        return { success: false, message: `Rustenvironmentcheckfailed: ${rustCheckResult.output}` };
    }
    async function testRust() {
        try {
            const rustConfig = await ensureRustConfigured();
            if (!rustConfig.success) {
                return { success: false, message: rustConfig.message };
            }
            const script = `
fn main() {
  println!("Rustnormal");
}`;
            const tempRustDir = "/tmp/test_rust_project";
            const tempRustSrcDir = `${tempRustDir}/src`;
            const tempRustFile = `${tempRustSrcDir}/main.rs`;
            const cargoToml = `
[package]
name = "test_rust"
version = "0.1.0"
edition = "2021"
[dependencies]
`;
            await executeTerminalCommand(`mkdir -p ${tempRustSrcDir}`);
            await executeTerminalCommand(`cat <<'EOF' > ${tempRustDir}/Cargo.toml\n${cargoToml}\nEOF`);
            await executeTerminalCommand(`cat <<'EOF' > ${tempRustFile}\n${script}\nEOF`);
            const compileResult = await executeTerminalCommand(`cd ${tempRustDir} && ${CARGO_MIRROR_ENV} && cargo build --release`);
            if (compileResult.exitCode !== 0 || hasError(compileResult.output)) {
                await executeTerminalCommand(`rm -rf ${tempRustDir}`);
                return { success: false, message: `Rust compilefailed: ${compileResult.output}` };
            }
            const execPath = `${tempRustDir}/target/release/test_rust`;
            const runResult = await executeTerminalCommand(execPath);
            await executeTerminalCommand(`rm -rf ${tempRustDir}`);
            if (runResult.exitCode !== 0 || hasError(runResult.output) || !runResult.output.includes("Rustnormal")) {
                return { success: false, message: `Rust failed: ${runResult.output}` };
            }
            return { success: true, message: "Rusttestsuccess" };
        }
        catch (error) {
            return { success: false, message: `Rusttestfailed: ${error.message}` };
        }
    }
    async function testC() {
        try {
            // checkgccyesnoavailable
            const gccCheckResult = await executeTerminalCommand("gcc --version");
            if (gccCheckResult.exitCode !== 0 || hasError(gccCheckResult.output)) {
                return { success: false, message: "GCCunavailable，correctinstalledgcc" };
            }
            const script = `
#include <stdio.h>
int main() {
  printf("Cnormal\\n");
  return 0;
}`;
            const tempCFile = "/tmp/test_c.c";
            const tempCExec = "/tmp/test_c";
            await executeTerminalCommand(`cat <<'EOF' > ${tempCFile}\n${script}\nEOF`);
            const compileResult = await executeTerminalCommand(`gcc -O3 -march=native -fopenmp ${tempCFile} -o ${tempCExec}`);
            if (compileResult.exitCode !== 0 || hasError(compileResult.output)) {
                await executeTerminalCommand(`rm -f ${tempCFile} ${tempCExec}`);
                return { success: false, message: `C compilefailed: ${compileResult.output}` };
            }
            const runResult = await executeTerminalCommand(tempCExec);
            await executeTerminalCommand(`rm -f ${tempCFile} ${tempCExec}`);
            if (runResult.exitCode !== 0 || hasError(runResult.output) || !runResult.output.includes("Cnormal")) {
                return { success: false, message: `C failed: ${runResult.output}` };
            }
            return { success: true, message: "Ctestsuccess" };
        }
        catch (error) {
            return { success: false, message: `Ctestfailed: ${error.message}` };
        }
    }
    async function testCpp() {
        try {
            // checkg++yesnoavailable
            const gppCheckResult = await executeTerminalCommand("g++ --version");
            if (gppCheckResult.exitCode !== 0 || hasError(gppCheckResult.output)) {
                return { success: false, message: "G++unavailable，correctinstalledg++" };
            }
            const script = `
#include <iostream>
int main() {
  std::cout << "C++normal" << std::endl;
  return 0;
}`;
            const tempCppFile = "/tmp/test_cpp.cpp";
            const tempCppExec = "/tmp/test_cpp";
            await executeTerminalCommand(`cat <<'EOF' > ${tempCppFile}\n${script}\nEOF`);
            const compileResult = await executeTerminalCommand(`g++ -O3 -march=native -fopenmp ${tempCppFile} -o ${tempCppExec}`);
            if (compileResult.exitCode !== 0 || hasError(compileResult.output)) {
                await executeTerminalCommand(`rm -f ${tempCppFile} ${tempCppExec}`);
                return { success: false, message: `C++ compilefailed: ${compileResult.output}` };
            }
            const runResult = await executeTerminalCommand(tempCppExec);
            await executeTerminalCommand(`rm -f ${tempCppFile} ${tempCppExec}`);
            if (runResult.exitCode !== 0 || hasError(runResult.output) || !runResult.output.includes("C++normal")) {
                return { success: false, message: `C++ failed: ${runResult.output}` };
            }
            return { success: true, message: "C++testsuccess" };
        }
        catch (error) {
            return { success: false, message: `C++testfailed: ${error.message}` };
        }
    }
    async function run_javascript_es5(params) {
        const script = params.script;
        if (!script || script.trim() === "") {
            throw new Error("wantscriptcontent");
        }
        return executeJavaScript(script);
    }
    async function run_javascript_file(params) {
        const filePath = params.file_path;
        if (!filePath || filePath.trim() === "") {
            throw new Error("want JavaScript file path");
        }
        const fileResult = await Tools.Files.read(filePath);
        if (!fileResult || !fileResult.content) {
            throw new Error(`nonefile: ${filePath}`);
        }
        return executeJavaScript(fileResult.content);
    }
    async function run_python(params) {
        const script = params.script;
        if (!script || script.trim() === "") {
            throw new Error("want Python scriptcontent");
        }
        // Use persistent venv interpreter
        const { pythonBin } = await ensurePersistentVenv();
        const pythonFlags = params.python_flags || "";
        const tempFilePath = "/tmp/temp_script.py";
        try {
            await executeTerminalCommand(`cat <<'EOF' > ${tempFilePath}\n${script}\nEOF`);
            const result = await executeTerminalCommand(`${pythonBin} ${pythonFlags} ${tempFilePath}`);
            if (result.exitCode === 0 && !hasError(result.output)) {
                return result.output.trim();
            }
            else {
                throw new Error(`Python scriptfailed:\n${result.output}`);
            }
        }
        finally {
            await executeTerminalCommand(`rm -f ${tempFilePath}`).catch(err => console.error(`deletetemporaryfilefailed: ${err.message}`));
        }
    }
    async function run_python_file(params) {
        const filePath = params.file_path;
        if (!filePath || filePath.trim() === "") {
            throw new Error("want Python file path");
        }
        const fileExistsResult = await executeTerminalCommand(`test -f ${filePath}`);
        if (fileExistsResult.exitCode !== 0 || hasError(fileExistsResult.output)) {
            throw new Error(`Python filenotinorpatherror: ${filePath}`);
        }
        // Use persistent venv interpreter
        const { pythonBin } = await ensurePersistentVenv();
        const pythonFlags = params.python_flags || "";
        const result = await executeTerminalCommand(`${pythonBin} ${pythonFlags} ${filePath}`);
        if (result.exitCode === 0 && !hasError(result.output)) {
            return result.output.trim();
        }
        else {
            throw new Error(`Python filefailed:\n${result.output}`);
        }
    }
    async function run_ruby(params) {
        const script = params.script;
        if (!script || script.trim() === "") {
            throw new Error("want Ruby scriptcontent");
        }
        const rubyFlags = params.ruby_flags || "";
        const tempFilePath = "/tmp/temp_script.rb";
        try {
            await executeTerminalCommand(`cat <<'EOF' > ${tempFilePath}\n${script}\nEOF`);
            const result = await executeTerminalCommand(`ruby ${rubyFlags} ${tempFilePath}`);
            if (result.exitCode === 0 && !hasError(result.output)) {
                return result.output.trim();
            }
            else {
                throw new Error(`Ruby scriptfailed:\n${result.output}`);
            }
        }
        finally {
            await executeTerminalCommand(`rm -f ${tempFilePath}`).catch(err => console.error(`deletetemporaryfilefailed: ${err.message}`));
        }
    }
    async function run_ruby_file(params) {
        const filePath = params.file_path;
        if (!filePath || filePath.trim() === "") {
            throw new Error("want Ruby file path");
        }
        const fileExistsResult = await executeTerminalCommand(`test -f ${filePath}`);
        if (fileExistsResult.exitCode !== 0 || hasError(fileExistsResult.output)) {
            throw new Error(`Ruby filenotinorpatherror: ${filePath}`);
        }
        const rubyFlags = params.ruby_flags || "";
        const result = await executeTerminalCommand(`ruby ${rubyFlags} ${filePath}`);
        if (result.exitCode === 0 && !hasError(result.output)) {
            return result.output.trim();
        }
        else {
            throw new Error(`Ruby filefailed:\n${result.output}`);
        }
    }
    async function run_go(params) {
        const script = params.script;
        if (!script || script.trim() === "") {
            throw new Error("want Go codecontent");
        }
        const buildFlags = params.build_flags || "";
        const tempDirPath = "/tmp/temp_go";
        const tempFilePath = `${tempDirPath}/main.go`;
        try {
            await executeTerminalCommand(`mkdir -p ${tempDirPath}`);
            await executeTerminalCommand(`cat <<'EOF' > ${tempFilePath}\n${script}\nEOF`);
            const compileResult = await executeTerminalCommand(`cd ${tempDirPath} && go build ${buildFlags} -o main main.go`);
            if (compileResult.exitCode !== 0 || hasError(compileResult.output)) {
                throw new Error(`Go codecompilefailed:\n${compileResult.output}`);
            }
            const result = await executeTerminalCommand(`${tempDirPath}/main`);
            if (result.exitCode === 0 && !hasError(result.output)) {
                return result.output.trim();
            }
            else {
                throw new Error(`Go codefailed:\n${result.output}`);
            }
        }
        finally {
            await executeTerminalCommand(`rm -rf ${tempDirPath}`).catch(err => console.error(`deletetemporarydirectoryfailed: ${err.message}`));
        }
    }
    async function run_go_file(params) {
        const filePath = params.file_path;
        if (!filePath || filePath.trim() === "") {
            throw new Error("want Go file path");
        }
        const fileExistsResult = await executeTerminalCommand(`test -f ${filePath}`);
        if (fileExistsResult.exitCode !== 0 || hasError(fileExistsResult.output)) {
            throw new Error(`Go filenotinorpatherror: ${filePath}`);
        }
        const buildFlags = params.build_flags || "";
        const tempExecPath = "/tmp/temp_go_exec";
        try {
            const compileResult = await executeTerminalCommand(`go build ${buildFlags} -o ${tempExecPath} ${filePath}`);
            if (compileResult.exitCode !== 0 || hasError(compileResult.output)) {
                throw new Error(`Go filecompilefailed:\n${compileResult.output}`);
            }
            const result = await executeTerminalCommand(tempExecPath);
            if (result.exitCode === 0 && !hasError(result.output)) {
                return result.output.trim();
            }
            else {
                throw new Error(`Go filefailed:\n${result.output}`);
            }
        }
        finally {
            await executeTerminalCommand(`rm -f ${tempExecPath}`).catch(err => console.error(`deletetemporaryfilefailed: ${err.message}`));
        }
    }
    async function run_rust(params) {
        const script = params.script;
        if (!script || script.trim() === "") {
            throw new Error("want Rust codecontent");
        }
        const rustConfig = await ensureRustConfigured();
        if (!rustConfig.success) {
            throw new Error(rustConfig.message);
        }
        const cargoFlags = params.cargo_flags || "--release";
        const buildMode = cargoFlags.includes("--release") ? "release" : "debug";
        const tempDirPath = "/tmp/temp_rust_project";
        try {
            const cargoToml = `
[package]
name = "temp_rust_script"
version = "0.1.0"
edition = "2021"

[dependencies]
      `;
            await executeTerminalCommand(`mkdir -p ${tempDirPath}/src`, 10000);
            await executeTerminalCommand(`cat <<'EOF' > ${tempDirPath}/Cargo.toml\n${cargoToml}\nEOF`);
            await executeTerminalCommand(`cat <<'EOF' > ${tempDirPath}/src/main.rs\n${script}\nEOF`);
            const compileResult = await executeTerminalCommand(`cd ${tempDirPath} && ${CARGO_MIRROR_ENV} && cargo build ${cargoFlags}`);
            if (compileResult.exitCode !== 0 || hasError(compileResult.output)) {
                throw new Error(`Rust codecompilefailed:\n${compileResult.output}`);
            }
            const execPath = `${tempDirPath}/target/${buildMode}/temp_rust_script`;
            const result = await executeTerminalCommand(execPath, 30000);
            if (result.exitCode === 0 && !hasError(result.output)) {
                return result.output.trim();
            }
            else {
                throw new Error(`Rust codefailed:\n${result.output}`);
            }
        }
        finally {
            await executeTerminalCommand(`rm -rf ${tempDirPath}`).catch(err => console.error(`deletetemporarydirectoryfailed: ${err.message}`));
        }
    }
    async function run_rust_file(params) {
        const filePath = params.file_path;
        if (!filePath || filePath.trim() === "") {
            throw new Error("want Rust file path");
        }
        const fileExistsResult = await executeTerminalCommand(`test -f ${filePath}`);
        if (fileExistsResult.exitCode !== 0 || hasError(fileExistsResult.output)) {
            throw new Error(`Rust filenotinorpatherror: ${filePath}`);
        }
        const rustConfig = await ensureRustConfigured();
        if (!rustConfig.success) {
            throw new Error(rustConfig.message);
        }
        const cargoFlags = params.cargo_flags || "--release";
        const buildMode = cargoFlags.includes("--release") ? "release" : "debug";
        const tempDirPath = "/tmp/temp_rust_project";
        try {
            const cargoToml = `
[package]
name = "temp_rust_script"
version = "0.1.0"
edition = "2021"

[dependencies]
      `;
            await executeTerminalCommand(`mkdir -p ${tempDirPath}/src`, 10000);
            await executeTerminalCommand(`cat <<'EOF' > ${tempDirPath}/Cargo.toml\n${cargoToml}\nEOF`);
            const readResult = await executeTerminalCommand(`cat ${filePath}`);
            if (readResult.exitCode !== 0 || hasError(readResult.output)) {
                throw new Error(`nonefile: ${filePath}`);
            }
            const fileContent = readResult.output;
            await executeTerminalCommand(`cat <<'EOF' > ${tempDirPath}/src/main.rs\n${fileContent}\nEOF`);
            const compileResult = await executeTerminalCommand(`cd ${tempDirPath} && ${CARGO_MIRROR_ENV} && cargo build ${cargoFlags}`);
            if (compileResult.exitCode !== 0 || hasError(compileResult.output)) {
                throw new Error(`Rust filecompilefailed:\n${compileResult.output}`);
            }
            const execPath = `${tempDirPath}/target/${buildMode}/temp_rust_script`;
            const result = await executeTerminalCommand(execPath, 30000);
            if (result.exitCode === 0 && !hasError(result.output)) {
                return result.output.trim();
            }
            else {
                throw new Error(`Rust itemfailed:\n${result.output}`);
            }
        }
        finally {
            await executeTerminalCommand(`rm -rf ${tempDirPath}`).catch(err => console.error(`deletetemporarydirectoryfailed: ${err.message}`));
        }
    }
    async function run_c(params) {
        const script = params.script;
        if (!script || script.trim() === "") {
            throw new Error("want C codecontent");
        }
        const compileFlags = params.compile_flags || "-O3 -march=native -fopenmp";
        const tempFilePath = "/tmp/temp_script.c";
        const tempExecPath = "/tmp/temp_script_c_exec";
        try {
            await executeTerminalCommand(`cat <<'EOF' > ${tempFilePath}\n${script}\nEOF`);
            const compileResult = await executeTerminalCommand(`gcc ${compileFlags} ${tempFilePath} -o ${tempExecPath}`);
            if (compileResult.exitCode !== 0 || hasError(compileResult.output)) {
                throw new Error(`C codecompilefailed:\n${compileResult.output}`);
            }
            const result = await executeTerminalCommand(tempExecPath);
            if (result.exitCode === 0 && !hasError(result.output)) {
                return result.output.trim();
            }
            else {
                throw new Error(`C codefailed:\n${result.output}`);
            }
        }
        finally {
            await executeTerminalCommand(`rm -f ${tempFilePath} ${tempExecPath}`).catch(err => console.error(`deletetemporaryfilefailed: ${err.message}`));
        }
    }
    async function run_c_file(params) {
        const filePath = params.file_path;
        if (!filePath || filePath.trim() === "") {
            throw new Error("want C file path");
        }
        const fileExistsResult = await executeTerminalCommand(`test -f ${filePath}`);
        if (fileExistsResult.exitCode !== 0 || hasError(fileExistsResult.output)) {
            throw new Error(`C filenotinorpatherror: ${filePath}`);
        }
        const compileFlags = params.compile_flags || "-O3 -march=native -fopenmp";
        const tempExecPath = "/tmp/temp_c_exec";
        try {
            const compileResult = await executeTerminalCommand(`gcc ${compileFlags} ${filePath} -o ${tempExecPath}`);
            if (compileResult.exitCode !== 0 || hasError(compileResult.output)) {
                throw new Error(`C filecompilefailed:\n${compileResult.output}`);
            }
            const result = await executeTerminalCommand(tempExecPath);
            if (result.exitCode === 0 && !hasError(result.output)) {
                return result.output.trim();
            }
            else {
                throw new Error(`C filefailed:\n${result.output}`);
            }
        }
        finally {
            await executeTerminalCommand(`rm -f ${tempExecPath}`).catch(err => console.error(`deletetemporaryfilefailed: ${err.message}`));
        }
    }
    async function run_cpp(params) {
        const script = params.script;
        if (!script || script.trim() === "") {
            throw new Error("want C++ codecontent");
        }
        const compileFlags = params.compile_flags || "-O3 -march=native -fopenmp";
        const tempFilePath = "/tmp/temp_script.cpp";
        const tempExecPath = "/tmp/temp_script_cpp_exec";
        try {
            await executeTerminalCommand(`cat <<'EOF' > ${tempFilePath}\n${script}\nEOF`);
            const compileResult = await executeTerminalCommand(`g++ ${compileFlags} ${tempFilePath} -o ${tempExecPath}`);
            if (compileResult.exitCode !== 0 || hasError(compileResult.output)) {
                throw new Error(`C++ codecompilefailed:\n${compileResult.output}`);
            }
            const result = await executeTerminalCommand(tempExecPath);
            if (result.exitCode === 0 && !hasError(result.output)) {
                return result.output.trim();
            }
            else {
                throw new Error(`C++ codefailed:\n${result.output}`);
            }
        }
        finally {
            await executeTerminalCommand(`rm -f ${tempFilePath} ${tempExecPath}`).catch(err => console.error(`deletetemporaryfilefailed: ${err.message}`));
        }
    }
    async function run_cpp_file(params) {
        const filePath = params.file_path;
        if (!filePath || filePath.trim() === "") {
            throw new Error("want C++ file path");
        }
        const fileExistsResult = await executeTerminalCommand(`test -f ${filePath}`);
        if (fileExistsResult.exitCode !== 0 || hasError(fileExistsResult.output)) {
            throw new Error(`C++ filenotinorpatherror: ${filePath}`);
        }
        const compileFlags = params.compile_flags || "-O3 -march=native -fopenmp";
        const tempExecPath = "/tmp/temp_cpp_exec";
        try {
            const compileResult = await executeTerminalCommand(`g++ ${compileFlags} ${filePath} -o ${tempExecPath}`);
            if (compileResult.exitCode !== 0 || hasError(compileResult.output)) {
                throw new Error(`C++ filecompilefailed:\n${compileResult.output}`);
            }
            const result = await executeTerminalCommand(tempExecPath);
            if (result.exitCode === 0 && !hasError(result.output)) {
                return result.output.trim();
            }
            else {
                throw new Error(`C++ filefailed:\n${result.output}`);
            }
        }
        finally {
            await executeTerminalCommand(`rm -f ${tempExecPath}`).catch(err => console.error(`deletetemporaryfilefailed: ${err.message}`));
        }
    }
    function wrap(func) {
        return async (params) => {
            try {
                const result = await func(params);
                complete({
                    success: true,
                    data: result,
                });
            }
            catch (error) {
                complete({
                    success: false,
                    message: error.message,
                    error_stack: error.stack,
                });
            }
        };
    }
    return {
        main,
        run_javascript_es5,
        run_javascript_file,
        install_python_packages,
        run_python,
        run_python_file,
        run_ruby,
        run_ruby_file,
        run_go,
        run_go_file,
        run_rust,
        run_rust_file,
        run_c,
        run_c_file,
        run_cpp,
        run_cpp_file,
        wrap
    };
})();
exports.main = codeRunner.wrap(codeRunner.main);
exports.run_javascript_es5 = codeRunner.wrap(codeRunner.run_javascript_es5);
exports.run_javascript_file = codeRunner.wrap(codeRunner.run_javascript_file);
exports.install_python_packages = codeRunner.wrap(codeRunner.install_python_packages);
exports.run_python = codeRunner.wrap(codeRunner.run_python);
exports.run_python_file = codeRunner.wrap(codeRunner.run_python_file);
exports.run_ruby = codeRunner.wrap(codeRunner.run_ruby);
exports.run_ruby_file = codeRunner.wrap(codeRunner.run_ruby_file);
exports.run_go = codeRunner.wrap(codeRunner.run_go);
exports.run_go_file = codeRunner.wrap(codeRunner.run_go_file);
exports.run_rust = codeRunner.wrap(codeRunner.run_rust);
exports.run_rust_file = codeRunner.wrap(codeRunner.run_rust_file);
exports.run_c = codeRunner.wrap(codeRunner.run_c);
exports.run_c_file = codeRunner.wrap(codeRunner.run_c_file);
exports.run_cpp = codeRunner.wrap(codeRunner.run_cpp);
exports.run_cpp_file = codeRunner.wrap(codeRunner.run_cpp_file);
