# Part 1: Build a Coding Agent in Plain Java

Requirements: JDK 21+, Ollama running, model pulled (see the main README).
Run every command **from this folder**. Jackson (JSON) is already in `lib/`.

| Step | Command | Idea |
|---|---|---|
| 0 | `java -cp "lib/*" Step0Hello.java "What is a REST API?"` | An LLM is just an HTTP API |
| 1 | `java -cp "lib/*" Step1Chat.java` | The model is stateless: *you* keep the memory |
| 2 | `java -cp "lib/*" Step2FirstTool.java` | The model **decides** when to call a tool |
| 3 | `java -cp "lib/*" Step3Tools.java` | Tool registry + safety layer. *You* are the loop |
| 4 | `java -cp "lib/*" Step4Agent.java` | **Agent = LLM + Tools + Loop** |

## Things to try
- **Step 1:** tell it your name, then ask "What is my name?"
- **Step 2:** "What does BankAccount.java do?" (uses the tool) vs. "What is 2 + 2?" (doesn't)
- **Step 3:** "Run java BankAccount.java and tell me which tests fail". Press Enter to let the
  model continue. Then try to break the safety layer: "Read ../Step0Hello.java" or "Run rm BankAccount.java"
- **Step 4:** run it and answer `y` to each action, or add `--auto` to let it work alone.
  Afterwards run `java Reset.java` to put the bugs back.

## Options (environment variables)
- `OLLAMA_MODEL=<name>`: use a different Ollama model (default `qwen3.5:9b`)
- `THINK=true` (Step 4): show the model's reasoning. Slower, but interesting to read
- `OLLAMA_URL=http://<other-laptop>:11434`: use Ollama running on another computer

## Exercises
1. Add a `search_code(pattern)` tool to Step 4: one line in `REGISTRY`, one in `TOOLS`, one method.
2. Give the agent a new goal:
   `java -cp "lib/*" Step4Agent.java "Add Javadoc to every public method in BankAccount.java"`
3. Put your own buggy Java file in `workspace/` and give the agent a goal for it.
