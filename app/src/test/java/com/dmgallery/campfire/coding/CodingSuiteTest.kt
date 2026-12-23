package com.dmgallery.campfire.coding

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CodingSuiteTest {

    private lateinit var tempRoot: File
    private lateinit var sandboxRoot: File
    private lateinit var fakePhoneStorageRoot: File
    private lateinit var sandbox: TermuxSandbox

    @Before
    fun setUp() {
        tempRoot = Files.createTempDirectory("campfire_coding_test_").toFile()
        sandboxRoot = File(tempRoot, "coding_sandbox")
        fakePhoneStorageRoot = File(tempRoot, "fake_phone_storage").apply { mkdirs() }
        sandbox = TermuxSandbox(sandboxRootDir = sandboxRoot)
    }

    @After
    fun tearDown() {
        tempRoot.deleteRecursively()
    }

    @Test
    fun `sandbox blocks path traversal and absolute paths outside workspace`() {
        val traversalPaths = listOf(
            "../secret.txt",
            "scripts/../../outside.sh",
            "/sdcard/Download/hack.sh",
            "/storage/emulated/0/DCIM/photo.jpg",
            "C:\\Windows\\System32\\cmd.exe"
        )

        for (badPath in traversalPaths) {
            var threw = false
            try {
                sandbox.resolveWorkspacePath(badPath, allowWorkspaceRoot = false)
            } catch (_: SecurityException) {
                threw = true
            }
            assertTrue("Expected SecurityException for path: $badPath", threw)
        }
    }

    @Test
    fun `sandbox static safety validator blocks external phone storage and privileged commands`() {
        val unsafeScripts = listOf(
            "#!/system/bin/sh\nrm -rf /sdcard/Download/*",
            "#!/system/bin/sh\ncat /storage/emulated/0/Documents/notes.txt",
            "#!/system/bin/sh\nsu -c 'id'",
            "#!/system/bin/sh\nam start -a android.intent.action.VIEW",
            "#!/system/bin/sh\npm install /data/local/tmp/app.apk"
        )

        for (script in unsafeScripts) {
            val res = sandbox.validateScriptSafety(script)
            assertFalse("Expected script to be flagged unsafe:\n$script", res.isSafe)
            assertTrue(res.violationReason.contains("Blocked by Termux Sandbox policy"))
        }

        val safeScript = """
            #!/system/bin/sh
            set -eu
            echo "Building in ${'$'}SANDBOX_WORKSPACE"
            mkdir -p build
            echo "done" > build/output.txt
        """.trimIndent()
        val safeRes = sandbox.validateScriptSafety(safeScript)
        assertTrue("Expected safe script to pass validation", safeRes.isSafe)
    }

    @Test
    fun `workspace file tools create edit read list search and delete strictly inside sandbox`() {
        val gate = CodingApprovalGate { CodingApprovalDecision(approved = false) }
        val tools = CodingTools(
            sandbox = sandbox,
            approvalGate = gate,
            externalPhoneRootProvider = { fakePhoneStorageRoot }
        )

        // 1. Create script
        val createRes = tools.createOrWriteScript(
            scriptPath = "src/hello.sh",
            content = "#!/system/bin/sh\necho \"Hello Campfire\"\n"
        )
        assertTrue(createRes.contains("Saved 'src/hello.sh'"))
        assertTrue(File(sandbox.workspaceDir, "src/hello.sh").exists())

        // 2. Edit script
        val editRes = tools.editSandboxFile(
            filePath = "src/hello.sh",
            targetText = "echo \"Hello Campfire\"",
            replacementText = "echo \"Hello Updated Sandbox\""
        )
        assertTrue(editRes.contains("Updated 'src/hello.sh'"))

        // 3. Read script
        val readRes = tools.readSandboxFile("src/hello.sh", 1, 10)
        assertTrue(readRes.contains("2: echo \"Hello Updated Sandbox\""))

        // 4. List files
        val listRes = tools.listSandboxFiles("")
        assertTrue(listRes.contains("src/hello.sh"))

        // 5. Search code
        val searchRes = tools.searchSandboxCode("Updated Sandbox", "sh")
        assertTrue(searchRes.contains("src/hello.sh:2:"))

        // 6. Delete file
        val deleteRes = tools.deleteSandboxFile("src/hello.sh")
        assertTrue(deleteRes.contains("Deleted 'src/hello.sh'"))
        assertFalse(File(sandbox.workspaceDir, "src/hello.sh").exists())
    }

    @Test
    fun `tool registration with litertlm does not throw`() {
        val gate = CodingApprovalGate { CodingApprovalDecision(approved = false) }
        val tools = CodingTools(
            sandbox = sandbox,
            approvalGate = gate,
            externalPhoneRootProvider = { fakePhoneStorageRoot }
        )
        val provider = com.google.ai.edge.litertlm.tool(tools)
        org.junit.Assert.assertNotNull(provider)
        val manager = com.google.ai.edge.litertlm.ToolManager(listOf(provider))
        val descriptions = manager.getToolsDescription()
        assertTrue(descriptions.size() >= 8)
        assertTrue(descriptions.toString().contains("create_or_write_script"))
    }

    @Test
    fun `runTermuxScript requires user permission and executes in isolated sandbox when approved`() {
        var approvalRequested = false
        varapprovedFlag = false

        val gate = CodingApprovalGate { req ->
            approvalRequested = true
            assertEquals(CodingApprovalType.RUN_TERMUX_SCRIPT, req.type)
            CodingApprovalDecision(approved = varapprovedFlag)
        }

        val tools = CodingTools(
            sandbox = sandbox,
            approvalGate = gate,
            externalPhoneRootProvider = { fakePhoneStorageRoot }
        )

        tools.createOrWriteScript(
            scriptPath = "test_job.sh",
            content = """
                #!/bin/sh
                echo "USER_ARG=${'$'}1"
                echo "CREATED_IN_SANDBOX" > result.txt
            """.trimIndent()
        )

        // Case 1: User denies permission
        varapprovedFlag = false
        val deniedOut = tools.runTermuxScript("test_job.sh", "alpha", 10)
        assertTrue(approvalRequested)
        assertTrue(deniedOut.startsWith("Refused: The user denied permission"))
        assertFalse(
            "Script must not run when user denies permission",
            File(sandbox.workspaceDir, "result.txt").exists()
        )

        // Case 2: User approves permission
        approvalRequested = false
        varapprovedFlag = true
        val approvedOut = tools.runTermuxScript("test_job.sh", "alpha", 10)
        assertTrue(approvalRequested)
        assertTrue("Expected SUCCESS in output, got:\n$approvedOut", approvedOut.contains("SUCCESS (exit 0)"))
        assertTrue(approvedOut.contains("USER_ARG=alpha"))
        assertEquals("CREATED_IN_SANDBOX", File(sandbox.workspaceDir, "result.txt").readText().trim())
    }

    @Test
    fun `external web search and phone file tools require explicit user approval before running`() {
        val samplePhoneFile = File(fakePhoneStorageRoot, "Documents/notes.py").apply {
            parentFile?.mkdirs()
            writeText("def calculate_tax(amount):\n    return amount * 0.07\n")
        }

        var allowExternal = false
        var webSearchCalled = false

        val gate = CodingApprovalGate { req ->
            CodingApprovalDecision(approved = allowExternal)
        }

        val tools = CodingTools(
            sandbox = sandbox,
            approvalGate = gate,
            externalPhoneRootProvider = { fakePhoneStorageRoot },
            webSearchRunner = { q ->
                webSearchCalled = true
                "Search results for: $q"
            }
        )

        // 1. Denied web search must not invoke webSearchRunner
        allowExternal = false
        val deniedWeb = tools.codingWebSearch("kotlin flow docs")
        assertFalse("Web search must not execute when denied", webSearchCalled)
        assertTrue(deniedWeb.startsWith("Refused:"))

        // 2. Approved web search executes
        allowExternal = true
        val approvedWeb = tools.codingWebSearch("kotlin flow docs")
        assertTrue(webSearchCalled)
        assertEquals("Search results for: kotlin flow docs", approvedWeb)

        // 3. Denied internal phone file search must not scan files
        allowExternal = false
        val deniedFileSearch = tools.searchInternalPhoneFiles("calculate_tax", "Documents")
        assertTrue(deniedFileSearch.startsWith("Refused:"))

        // 4. Approved internal phone file search finds match read-only
        allowExternal = true
        val approvedFileSearch = tools.searchInternalPhoneFiles("calculate_tax", "Documents")
        assertTrue(approvedFileSearch.contains("Documents/notes.py:1:"))

        // 5. Approved copyPhoneFileToSandbox copies into sandbox without modifying phone file
        val copyRes = tools.copyPhoneFileToSandbox("Documents/notes.py", "imported/notes.py")
        assertTrue(copyRes.contains("Copied 'Documents/notes.py' into sandbox workspace at 'imported/notes.py'"))
        val sandboxCopy = File(sandbox.workspaceDir, "imported/notes.py")
        assertTrue(sandboxCopy.exists())

        // Modify the sandbox copy and verify the phone file is untouched
        tools.editSandboxFile("imported/notes.py", "0.07", "0.08")
        assertTrue(sandboxCopy.readText().contains("0.08"))
        assertTrue(
            "Original phone file must remain completely untouched",
            samplePhoneFile.readText().contains("0.07")
        )
    }

    @Test
    fun `coding prompt includes sandbox rules and live workspace file snapshot`() {
        sandbox.writeWorkspaceFile("app.py", "print('hi')\n")
        val prompt = CodingPrompt.buildSystemPrompt(
            sandbox = sandbox,
            additionalUserInstructions = "Prefer Python 3."
        )
        assertTrue(prompt.contains("IN-APP TERMUX SANDBOX RULES"))
        assertTrue(prompt.contains("PERMISSION, APPROVAL & ANTI-LOOP RULES"))
        assertTrue(prompt.contains("- app.py"))
        assertTrue(prompt.contains("Prefer Python 3."))
    }

    @Test
    fun `circuit breaker and shell compatibility guard prevent infinite rewrite loops`() {
        val gate = CodingApprovalGate { CodingApprovalDecision(approved = true) }
        val tools = CodingTools(
            sandbox = sandbox,
            approvalGate = gate,
            externalPhoneRootProvider = { fakePhoneStorageRoot }
        )

        // 1. Markdown fences are stripped automatically and bash declare -a is flagged immediately
        val bashArrayWrite = tools.createOrWriteScript(
            scriptPath = "bad_array.sh",
            content = "```bash\n#!/system/bin/sh\ndeclare -a sieve\necho hi\n```"
        )
        assertTrue("Expected declare -a compatibility warning", bashArrayWrite.contains("compatibility error"))
        val savedText = File(sandbox.workspaceDir, "bad_array.sh").readText()
        assertFalse("Markdown fences should be stripped", savedText.contains("```"))

        // 2. Identical consecutive writes are blocked by the circuit breaker
        val duplicateWrite = tools.createOrWriteScript(
            scriptPath = "bad_array.sh",
            content = "#!/system/bin/sh\ndeclare -a sieve\necho hi\n"
        )
        assertTrue(duplicateWrite.contains("CIRCUIT BREAKER"))

        // 3. Per-turn write limit (3 writes max) trips on 4th write
        tools.createOrWriteScript("s1.sh", "#!/bin/sh\necho 1\n")
        tools.createOrWriteScript("s2.sh", "#!/bin/sh\necho 2\n")
        val fourthWrite = tools.createOrWriteScript("s3.sh", "#!/bin/sh\necho 3\n")
        assertTrue("Expected 4th write in single turn to trip circuit breaker", fourthWrite.contains("CIRCUIT BREAKER"))
    }

    @Test
    fun `all 10 tools are registered with litertlm in snake_case`() {
        val gate = CodingApprovalGate { CodingApprovalDecision(approved = false) }
        val tools = CodingTools(
            sandbox = sandbox,
            approvalGate = gate,
            externalPhoneRootProvider = { fakePhoneStorageRoot }
        )
        val provider = com.google.ai.edge.litertlm.tool(tools)
        val manager = com.google.ai.edge.litertlm.ToolManager(listOf(provider))
        val toolSet = manager.getToolsDescription()

        val expectedTools = listOf(
            "create_or_write_script",
            "edit_sandbox_file",
            "read_sandbox_file",
            "list_sandbox_files",
            "search_sandbox_code",
            "delete_sandbox_file",
            "run_termux_script",
            "coding_web_search",
            "search_internal_phone_files",
            "copy_phone_file_to_sandbox"
        )
        for (tool in expectedTools) {
            assertTrue("Expected tool '$tool' in ToolManager descriptions", toolSet.toString().contains(tool))
        }
    }

    @Test
    fun `fallback parser extracts tool call from raw tag call syntax and JSON`() {
        // 1. LiteRT-LM call: syntax inside <|tool_call> tags
        val rawCall = "<|tool_call>call:create_or_write_script{script_path: \"scripts/prime.py\", content: \"def is_prime(n): return n > 1\"}<|>"
        val parsed1 = CodingToolFallback.extractToolCall(rawCall)
        org.junit.Assert.assertNotNull(parsed1)
        assertEquals("create_or_write_script", parsed1!!.toolName)
        assertEquals("scripts/prime.py", parsed1.arguments["script_path"])
        assertEquals("def is_prime(n): return n > 1", parsed1.arguments["content"])

        // 2. JSON tool call inside <tool_call> tags
        val rawJson = """
            <tool_call>
            {"name": "create_or_write_script", "arguments": {"script_path": "main.py", "content": "print('hello')"}}
            </tool_call>
        """.trimIndent()
        val parsed2 = CodingToolFallback.extractToolCall(rawJson)
        org.junit.Assert.assertNotNull(parsed2)
        assertEquals("create_or_write_script", parsed2!!.toolName)
        assertEquals("main.py", parsed2.arguments["script_path"])
        assertEquals("print('hello')", parsed2.arguments["content"])

        // 3. Function-style syntax without tags
        val funcCall = "create_or_write_script(\"scripts/calc.py\", \"return 42\")"
        val parsed3 = CodingToolFallback.extractToolCall(funcCall)
        org.junit.Assert.assertNotNull(parsed3)
        assertEquals("create_or_write_script", parsed3!!.toolName)
        assertEquals("scripts/calc.py", parsed3.arguments["script_path"])
        assertEquals("return 42", parsed3.arguments["content"])
    }

    @Test
    fun `fallback execution writes file to sandbox workspace`() {
        val gate = CodingApprovalGate { CodingApprovalDecision(approved = true) }
        val tools = CodingTools(sandbox = sandbox, approvalGate = gate)
        val call = FallbackToolCall(
            toolName = "create_or_write_script",
            arguments = mapOf(
                "script_path" to "scripts/solution.py",
                "content" to "print('solved')"
            )
        )
        val result = CodingToolFallback.executeFallback(call, tools)
        assertTrue(result.contains("Saved 'scripts/solution.py'"))
        val written = File(sandbox.workspaceDir, "scripts/solution.py")
        assertTrue(written.exists())
        assertEquals("print('solved')", written.readText().trim())
    }

    @Test
    fun `code block extraction and path derivation work accurately`() {
        val markdown = """
            Here is the code you requested:
            ```python
            # filename: scripts/custom_sieve.py
            def sieve(n):
                return [2, 3, 5, 7]
            ```
        """.trimIndent()

        val blocks = CodingToolFallback.extractCodeBlocks(markdown)
        assertEquals(1, blocks.size)
        assertEquals("python", blocks[0].language)
        assertTrue(blocks[0].content.contains("def sieve(n):"))

        val path = CodingToolFallback.deriveFilePathForCode(blocks[0], "Write a sieve")
        assertEquals("scripts/custom_sieve.py", path)

        // Test fallback path derivation from prompt hint
        val noCommentBlock = CodeBlock(language = "python", content = "print('hi')")
        val derivedFromPrompt = CodingToolFallback.deriveFilePathForCode(noCommentBlock, "Write code in prime_counter.py")
        assertEquals("scripts/prime_counter.py", derivedFromPrompt)

        // Test fallback path from language
        val bashBlock = CodeBlock(language = "bash", content = "echo test")
        val derivedFromBash = CodingToolFallback.deriveFilePathForCode(bashBlock, "check memory")
        assertEquals("scripts/run.sh", derivedFromBash)
    }

    @Test
    fun `enrichReplyWithCode guarantees code is output in chat and prevents no response generated`() {
        // Case 1: Reply was empty because model only emitted a tool call, but file was written to sandbox
        sandbox.writeWorkspaceFile("scripts/calc.py", "def add(a, b): return a + b\n")
        val enriched1 = CodingToolFallback.enrichReplyWithCode(
            replyText = "<|tool_call>call:create_or_write_script{...}<|>",
            lastWrittenFilePath = "scripts/calc.py",
            sandbox = sandbox
        )
        assertTrue("Enriched reply must include generated code block", enriched1.contains("```py") || enriched1.contains("```python"))
        assertTrue(enriched1.contains("def add(a, b): return a + b"))
        assertTrue(enriched1.contains("Generated code (`scripts/calc.py`):"))

        // Case 2: Reply already contains code block, should not duplicate
        val existingReply = "Here is the code:\n```python\nprint(1)\n```"
        val enriched2 = CodingToolFallback.enrichReplyWithCode(
            replyText = existingReply,
            lastWrittenFilePath = "scripts/calc.py",
            sandbox = sandbox
        )
        assertEquals(existingReply, enriched2)

        // Case 3: Completely empty reply and no file written returns helpful guidance instead of "(No response generated)"
        val enriched3 = CodingToolFallback.enrichReplyWithCode(
            replyText = "",
            lastWrittenFilePath = null,
            sandbox = sandbox
        )
        assertFalse(enriched3.contains("(No response generated)"))
        assertTrue(enriched3.contains("I couldn't generate a response"))
    }

    @Test
    fun `fallback parser recovers from native LiteRT-LM FC error with unquoted content, nested braces, and malformed tags`() {
        val gate = CodingApprovalGate { CodingApprovalDecision(approved = true) }
        val tools = CodingTools(sandbox = sandbox, approvalGate = gate)

        // Exact pattern reported when LiteRT-LM native FC grammar crashes on unquoted shebang and f-string braces
        val reportedNativeError = """
            Status Code: 3. Message: Failed to parse tool calls from code block: call:create_or_write_script{content:#!/usr/bin/env python3
            import math

            def sieve_of_eratosthenes(limit):
                if limit < 2:
                    return []
                primes = [True] * (limit + 1)
                primes[0] = primes[1] = False
                for p in range(2, int(math.sqrt(limit)) + 1):
                    if primes[p]:
                        for i in range(p * p, limit + 1, p):
                            primes[i] = False
                return [p for p, is_prime in enumerate(primes) if is_prime]

            def main():
                limit = 10000
                primes = sieve_of_eratosthenes(limit)
                with open("primes.txt", "w") as f:
                    for p in primes:
                        f.write(f"{p}\n")
                print(f"Prime count: {len(primes)}")

            if __name__ == "__main__":
                main()
            }<tool_call|>
        """.trimIndent()

        val parsed = CodingToolFallback.extractToolCall(reportedNativeError)
        org.junit.Assert.assertNotNull(parsed)
        assertEquals("create_or_write_script", parsed!!.toolName)
        val content = parsed.arguments["content"].orEmpty()
        assertTrue("Content must contain shebang", content.contains("#!/usr/bin/env python3"))
        assertTrue("Content must retain f-string braces and full script", content.contains("{p}") && content.contains("primes.txt"))
        assertTrue("Content must retain main execution block", content.contains("main()"))

        // Execute recovery and verify file is written to sandbox
        val result = CodingToolFallback.executeFallback(parsed, tools, "Calculate primes with Sieve")
        assertTrue(result.contains("Saved 'scripts/"))

        val workspaceFiles = sandbox.workspaceDir.walkTopDown().filter { it.isFile }.toList()
        assertTrue("Sandbox workspace must have the recovered file", workspaceFiles.isNotEmpty())
        val writtenFile = workspaceFiles.first()
        assertTrue(writtenFile.readText().contains("sieve_of_eratosthenes"))

        // Enriched reply formats the recovered code cleanly
        val enriched = CodingToolFallback.enrichReplyWithCode(
            replyText = reportedNativeError,
            lastWrittenFilePath = sandbox.toWorkspaceRelativePath(writtenFile),
            sandbox = sandbox
        )
        assertFalse("Raw status code error must be stripped", enriched.contains("Status Code: 3"))
        assertFalse("Raw tool call tags must be stripped", enriched.contains("<tool_call|>"))
        assertTrue("Enriched reply must contain syntax-highlighted code fence", enriched.contains("```python") || enriched.contains("```py"))
        assertTrue("Enriched reply must include script content", enriched.contains("sieve_of_eratosthenes"))
    }

    @Test
    fun `run intent detection identifies execute keywords accurately`() {
        val promptsWithRun = listOf(
            "Write a Python script in scripts/prime.py and run it.",
            "Can you execute the script now?",
            "Please test the script in sandbox",
            "benchmark this sieve algorithm",
            "Write a shell script to list files then launch it",
            "eval the generated code"
        )
        for (prompt in promptsWithRun) {
            assertTrue("Expected run intent for: '$prompt'", CodingViewModel.hasRunIntent(prompt))
        }

        val promptsWithoutRun = listOf(
            "Write a Python script in scripts/prime.py",
            "Explain how the sieve of Eratosthenes works",
            "What files are in the workspace?",
            "Add comments to the calculate function"
        )
        for (prompt in promptsWithoutRun) {
            assertFalse("Expected NO run intent for: '$prompt'", CodingViewModel.hasRunIntent(prompt))
        }
    }

    @Test
    fun `direct run command identifies run commands and script filenames`() {
        val directCommands = listOf(
            "run",
            "run it",
            "run script",
            "run the script",
            "execute",
            "execute it",
            "test it",
            "run scripts/prime_sieve.py",
            "execute main.py",
            "test test_job.sh"
        )
        for (cmd in directCommands) {
            assertTrue("Expected direct run command for: '$cmd'", CodingViewModel.isDirectRunCommand(cmd))
        }

        val nonDirectCommands = listOf(
            "Write a script that runs fast",
            "Why did the run fail?",
            "Create a new python script"
        )
        for (cmd in nonDirectCommands) {
            assertFalse("Expected NOT direct run command for: '$cmd'", CodingViewModel.isDirectRunCommand(cmd))
        }
    }

    @Test
    fun `CodingChatMessage retains scriptPath for interactive action card in chat`() {
        val msg = CodingChatMessage(
            fromUser = false,
            text = "Here is your script:\n```python\nprint('hello')\n```",
            scriptPath = "scripts/hello.py",
            toolActivities = listOf("Sandbox file written: scripts/hello.py (3 lines)")
        )
        assertEquals("scripts/hello.py", msg.scriptPath)
        assertFalse(msg.fromUser)
        assertEquals(1, msg.toolActivities.size)
    }

    @Test
    fun `embedded python runner executes python scripts and generates output files in workspace`() {
        val script = """
            #!/usr/bin/env python3
            import sys
            import math

            def is_prime(n):
                if n < 2:
                    return False
                for i in range(2, int(n ** 0.5) + 1):
                    if n % i == 0:
                        return False
                return True

            primes = []
            for i in range(2, 50):
                if is_prime(i):
                    primes.append(i)

            with open("primes.txt", "w") as f:
                for p in primes:
                    f.write(f"{p}\n")

            print(f"Computed {len(primes)} primes up to 50")
        """.trimIndent()

        val scriptFile = sandbox.writeWorkspaceFile("scripts/test_primes.py", script)
        val result = sandbox.executeScript("scripts/test_primes.py")

        assertEquals(0, result.exitCode)
        assertFalse(result.timedOut)
        assertTrue(result.stdout.contains("Computed 15 primes up to 50"))
        val createdFile = File(sandbox.workspaceDir, "primes.txt")
        assertTrue(createdFile.exists())
        val lines = createdFile.readLines()
        assertEquals(15, lines.size)
        assertEquals("2", lines.first())
        assertEquals("47", lines.last())
    }

    @Test
    fun `embedded python runner handles sys argv os and json`() {
        val script = """
            import sys
            import os
            import json

            print("ARG0:", sys.argv[0])
            print("ARG1:", sys.argv[1])
            data = {"status": "ok", "count": 42}
            print(json.dumps(data))
        """.trimIndent()

        val scriptFile = sandbox.writeWorkspaceFile("scripts/test_sys.py", script)
        val result = EmbeddedPythonRunner.execute(
            scriptFile = scriptFile,
            scriptContent = script,
            arguments = listOf("my_custom_arg"),
            workspaceDir = sandbox.workspaceDir,
            homeDir = sandbox.homeDir,
            tmpDir = sandbox.tmpDir,
            timeoutSeconds = 30,
            scriptRelativePath = "scripts/test_sys.py"
        )

        assertEquals(0, result.exitCode)
        assertTrue(result.stdout.contains("ARG0: scripts/test_sys.py"))
        assertTrue(result.stdout.contains("ARG1: my_custom_arg"))
        assertTrue(result.stdout.contains("\"status\": \"ok\""))
        assertTrue(result.stdout.contains("\"count\": 42"))
    }

    @Test
    fun `sandbox execution catches missing command and returns exit code 127 without crashing`() {
        // A non-existent command in shebang
        val badScript = "#!/usr/bin/definitely_not_a_real_command_xyz_123\necho hi\n"
        sandbox.writeWorkspaceFile("scripts/bad.sh", badScript)
        val result = sandbox.executeScript("scripts/bad.sh")
        assertEquals(127, result.exitCode)
        assertTrue(result.stderr.contains("Cannot run program") || result.stderr.contains("not found"))
    }

    @Test
    fun `stripCodeDelimiters cleanly removes tool call delimiters from front and back of code`() {
        // Case 1: Simple code with <| front and |> back
        val raw1 = "<|print('hello world')|>"
        assertEquals("print('hello world')", CodingToolFallback.stripCodeDelimiters(raw1).trim())

        // Case 2: Code with <| on line 1 and |> on last line
        val raw2 = """
            <|
            def calculate_fib(n):
                a, b = 0, 1
                for _ in range(n):
                    a, b = b, a + b
                return a
            |>
        """.trimIndent()
        val cleaned2 = CodingToolFallback.stripCodeDelimiters(raw2).trim()
        assertFalse(cleaned2.contains("<|"))
        assertFalse(cleaned2.contains("|>"))
        assertTrue(cleaned2.startsWith("def calculate_fib(n):"))
        assertTrue(cleaned2.endsWith("return a"))

        // Case 3: Language tag on line 1 with <| e.g. <|python
        val raw3 = "<|python\nimport sys\nprint(sys.version)\n|>"
        val cleaned3 = CodingToolFallback.stripCodeDelimiters(raw3).trim()
        assertFalse(cleaned3.contains("<|"))
        assertFalse(cleaned3.contains("|>"))
        assertEquals("import sys\nprint(sys.version)", cleaned3)

        // Case 4: Delimiters inside markdown code fence
        val raw4 = "```python\n<|\nprint(42)\n|>\n```"
        val cleaned4 = CodingToolFallback.stripCodeDelimiters(raw4).trim()
        assertEquals("print(42)", cleaned4)

        // Case 5: Delimiters outside markdown code fence
        val raw5 = "<|\n```python\nprint(42)\n```\n|>"
        val cleaned5 = CodingToolFallback.stripCodeDelimiters(raw5).trim()
        assertEquals("print(42)", cleaned5)

        // Case 6: Preserves internal language operators (<, >, |) inside the code
        val raw6 = """
            <|
            def bitwise_check(a, b, c):
                if a < b and b > c:
                    return a | b
                return 0
            |>
        """.trimIndent()
        val cleaned6 = CodingToolFallback.stripCodeDelimiters(raw6).trim()
        assertTrue(cleaned6.contains("if a < b and b > c:"))
        assertTrue(cleaned6.contains("return a | b"))
        assertFalse(cleaned6.contains("<|"))
        assertFalse(cleaned6.contains("|>"))
    }

    @Test
    fun `createOrWriteScript strips tool delimiters before saving to sandbox`() {
        val gate = CodingApprovalGate { CodingApprovalDecision(approved = true) }
        val tools = CodingTools(sandbox = sandbox, approvalGate = gate)

        val rawScript = """
            <|
            #!/usr/bin/env python3
            import math
            print(math.sqrt(144))
            |>
        """.trimIndent()

        val res = tools.createOrWriteScript("scripts/calc_sqrt.py", rawScript)
        assertTrue(res.contains("Saved 'scripts/calc_sqrt.py'"))

        val savedFile = File(sandbox.workspaceDir, "scripts/calc_sqrt.py")
        assertTrue(savedFile.exists())
        val savedContent = savedFile.readText()
        assertFalse("Saved file must NOT contain <| delimiter", savedContent.contains("<|"))
        assertFalse("Saved file must NOT contain |> delimiter", savedContent.contains("|>"))
        assertTrue("Saved file must start with shebang", savedContent.trim().startsWith("#!/usr/bin/env python3"))
    }

    @Test
    fun `stripRawToolTags removes delimiters from markdown blocks and response text`() {
        val rawResponse = """
            I created the solution for you:

            ```python
            <|
            def add(a, b):
                return a + b
            |>
            ```

            Let me know if you want me to run it!
        """.trimIndent()

        val cleaned = CodingToolFallback.stripRawToolTags(rawResponse)
        assertFalse("Cleaned response must NOT contain <|", cleaned.contains("<|"))
        assertFalse("Cleaned response must NOT contain |>", cleaned.contains("|>"))
        assertTrue("Cleaned response must retain markdown fence", cleaned.contains("```python"))
        assertTrue("Cleaned response must retain function", cleaned.contains("def add(a, b):"))
    }

    @Test
    fun `executeScript on empty or blank script returns error exit code with diagnostic message`() {
        val emptyFile = File(sandbox.workspaceDir, "scripts/empty.py").apply {
            parentFile?.mkdirs()
            writeText("")
        }
        val result = sandbox.executeScript("scripts/empty.py")
        assertEquals(1, result.exitCode)
        assertTrue(result.stderr.contains("is empty (0 bytes)"))
        assertTrue(result.stderr.contains("No code was found to execute"))
    }

    @Test
    fun `createOrWriteScript rejects empty content and does not create 0-byte file`() {
        val gate = CodingApprovalGate { CodingApprovalDecision(approved = true) }
        val tools = CodingTools(sandbox = sandbox, approvalGate = gate)
        val res = tools.createOrWriteScript("scripts/blank.py", "   ")
        assertTrue(res.contains("Cannot write an empty script file"))
        assertFalse(File(sandbox.workspaceDir, "scripts/blank.py").exists())
    }

    @Test
    fun `stopRunningExecution can be safely called even when no process is active`() {
        sandbox.stopRunningExecution()
    }

    @Test
    fun `stripCodeDelimiters removes inverted delimiters with pipe-gt at front and lt-pipe at back`() {
        // Case 1: |> at front and <| at back
        val inverted1 = "|>print('hello from inverted')<|"
        assertEquals("print('hello from inverted')", CodingToolFallback.stripCodeDelimiters(inverted1).trim())

        // Case 2: Multiline with |> at front and <| at back
        val inverted2 = """
            |>
            #!/usr/bin/env python3
            def is_prime(n):
                return n > 1
            print(is_prime(7))
            <|
        """.trimIndent()
        val cleaned2 = CodingToolFallback.stripCodeDelimiters(inverted2).trim()
        assertFalse(cleaned2.contains("|>"))
        assertFalse(cleaned2.contains("<|"))
        assertTrue(cleaned2.startsWith("#!/usr/bin/env python3"))
        assertTrue(cleaned2.endsWith("print(is_prime(7))"))

        // Case 3: Gemma 4 string-quote delimiter format <|"..."|>
        val gemmaQuoted = "<|\"print(123)\"|>"
        assertEquals("print(123)", CodingToolFallback.stripCodeDelimiters(gemmaQuoted).trim())
    }

    @Test
    fun `CodingFeedback extracts errorSnippet around traceback line and formats staticCheckReport`() {
        val scriptLines = (1..20).joinToString("\n") { lineNo ->
            if (lineNo == 9) "    if _prime(n):" else "    x_$lineNo = $lineNo"
        }
        sandbox.writeWorkspaceFile("scripts/primes.py", scriptLines)

        val stderr = """
            Traceback (most recent call last):
              File "scripts/primes.py", line 18, in <module>
                main()
              File "scripts/primes.py", line 9, in check
                if _prime(n):
            NameError: name '_prime' is not defined
        """.trimIndent()

        val snippet = CodingFeedback.errorSnippet(sandbox, stderr)
        org.junit.Assert.assertNotNull(snippet)
        assertTrue(snippet!!.contains("Code around the error (scripts/primes.py):"))
        assertTrue(snippet.contains(">> 9 |     if _prime(n):"))
        assertTrue(snippet.contains("   5 |     x_5 = 5"))
        assertTrue(snippet.contains("   13 |     x_13 = 13"))
        assertTrue(snippet.contains("Fix ONLY this spot with edit_sandbox_file"))

        val staticReport = CodingFeedback.staticCheckReport(
            "scripts/primes.py",
            listOf("line 9: undefined name '_prime'")
        )
        assertTrue(staticReport.contains("STATIC CHECK FOUND PROBLEMS in scripts/primes.py"))
        assertTrue(staticReport.contains("- line 9: undefined name '_prime'"))
        assertEquals("", CodingFeedback.staticCheckReport("scripts/primes.py", emptyList()))
    }

    @Test
    fun `compactHistoryMessage replaces old code blocks and file dumps with stub`() {
        val oldAssistantTurn = """
            Here is your script:
            ```python
            def big_function():
                print("line 1")
                print("line 2")
            ```
            And here is the read dump:
            === scripts/primes.py (lines 1..3 of 20) ===
            1: import math
            2: def is_prime(n):
            3:     return True
        """.trimIndent()

        val compacted = CodingViewModel.compactHistoryMessage(oldAssistantTurn)
        assertFalse(compacted.contains("def big_function"))
        assertFalse(compacted.contains("1: import math"))
        assertTrue(compacted.contains("(file contents omitted; re-read if needed)"))
    }

    @Test
    fun `LoopGuard detects digit stream runaway loops and ignores normal text`() {
        val normalText = """
            def calculate_primes(limit):
                primes = []
                for num in range(2, limit + 1):
                    if all(num % i != 0 for i in range(2, int(num**0.5) + 1)):
                        primes.append(num)
                return primes
        """.trimIndent()
        assertFalse(LoopGuard.runawayTail(normalText))

        val digitLoop = "user wants me to set a limit at 20,0 which ill assume means " + "2,00000000,00000000,".repeat(20)
        assertTrue(LoopGuard.runawayTail(digitLoop))

        val trimmed = LoopGuard.trimRunaway(digitLoop)
        assertTrue(trimmed.length < digitLoop.length)
        assertTrue(trimmed.startsWith("user wants me to set a limit at 20,0 which ill assume means"))
    }

    @Test
    fun `CodingPrompt sampling and formatting configuration updates are active`() {
        assertEquals(0.8f, CodingPrompt.DEFAULT_TEMPERATURE, 0.001f)
        assertEquals(64, CodingPrompt.DEFAULT_TOP_K)
        assertEquals(0.95f, CodingPrompt.DEFAULT_TOP_P, 0.001f)
        assertTrue(CodingPrompt.SYSTEM_PROMPT.contains("Write numbers without thousands separators (20000, not 20,000)"))
    }

    private var varapprovedFlag: Boolean = false
}
