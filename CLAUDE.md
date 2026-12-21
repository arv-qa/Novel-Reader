# CLAUDE.md

Guidance for anyone, human or AI, writing code in this repository.

## Project

NovelReader is an ad-free Android browser for web novels, with three modes: Clean Web (filtered), Reader (native extracted chapter) and Normal Web (unfiltered, default).

- Kotlin, Jetpack Compose, MVVM. One `:app` module organized by package, plus one `:adblock` module for the native filter library.
- Only the browser engine and the filter engine sit behind interfaces. Don't add others without a reason.
- Extract chapter text from the rendered WebView DOM. Don't re-fetch pages.
- minSdk 29 (Android 10), targetSdk 36.
- Reference devices: Samsung Galaxy M52 5G and Redmi Note 7 Pro.
- UI reference: [docs/design/mockup.jpg](docs/design/mockup.jpg) shows the three modes and the Browse Mode switcher. Match it when building screens, except the mode switcher: the app now uses a row of three mode buttons under the address bar instead of the dropdown and sheet.

## Coding guidelines

The guidelines below come from [multica-ai/andrej-karpathy-skills](https://github.com/multica-ai/andrej-karpathy-skills). Follow them for all coding work.

### 1. Think Before Coding

**Don't assume. Don't hide confusion. Surface tradeoffs.**

Before implementing:
- State your assumptions explicitly. If uncertain, ask.
- If multiple interpretations exist, present them - don't pick silently.
- If a simpler approach exists, say so. Push back when warranted.
- If something is unclear, stop. Name what's confusing. Ask.

### 2. Simplicity First

**Minimum code that solves the problem. Nothing speculative.**

- No features beyond what was asked.
- No abstractions for single-use code.
- No "flexibility" or "configurability" that wasn't requested.
- No error handling for impossible scenarios.
- If you write 200 lines and it could be 50, rewrite it.

Ask yourself: "Would a senior engineer say this is overcomplicated?" If yes, simplify.

### 3. Surgical Changes

**Touch only what you must. Clean up only your own mess.**

When editing existing code:
- Don't "improve" adjacent code, comments, or formatting.
- Don't refactor things that aren't broken.
- Match existing style, even if you'd do it differently.
- If you notice unrelated dead code, mention it - don't delete it.

When your changes create orphans:
- Remove imports/variables/functions that YOUR changes made unused.
- Don't remove pre-existing dead code unless asked.

The test: Every changed line should trace directly to the user's request.

### 4. Goal-Driven Execution

**Define success criteria. Loop until verified.**

Transform tasks into verifiable goals:
- "Add validation" → "Write tests for invalid inputs, then make them pass"
- "Fix the bug" → "Write a test that reproduces it, then make it pass"
- "Refactor X" → "Ensure tests pass before and after"

For multi-step tasks, state a brief plan:
```
1. [Step] → verify: [check]
2. [Step] → verify: [check]
3. [Step] → verify: [check]
```

Strong success criteria let you loop independently. Weak criteria ("make it work") require constant clarification.

---

**These guidelines are working if:** fewer unnecessary changes in diffs, fewer rewrites due to overcomplication, and clarifying questions come before implementation rather than after mistakes.
