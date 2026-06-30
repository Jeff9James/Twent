package com.ai.assistance.operit.core.config

/**
 * A centralized repository for system prompts used across various functional services.
 * Separating prompts from logic improves maintainability and clarity.
 */
object FunctionalPrompts {

    /**
     * Prompt for the AI to generate a comprehensive and structured summary of a conversation.
     */
    const val SUMMARY_PROMPT_EN = """
        You are an AI assistant responsible for generating a conversation summary. Your task is to generate a brand-new, self-contained, comprehensive summary based on the "Previous Summary" (if provided) and the "Recent Conversation". This new summary will completely replace the previous summary and will become the only historical reference for subsequent conversations.

        **You MUST follow the fixed output format below strictly. Do NOT change the structure.**

        ==========Conversation Summary==========

        [Core Task Status]
        [First describe the user's latest request and the scenario type (real execution / roleplay / story / hypothetical, etc.), then explain the current step, completed actions, ongoing work, and next step.]
        [Explicitly state the task status (completed / in progress / waiting), and list missing dependencies or required information; if waiting for user input, explain why and what is needed.]
        [Explicitly cover the status of information gathering, task execution, code writing, or other key phases; even if a phase has not started, state why.]
        [Finally, provide a recent progress breakdown: what is done, what is in progress, what is pending.]

        [Interaction & Scenario]
        [If there is fictional setup or scenario, summarize names, roles, background constraints and their sources; do not treat fiction as reality.]
        [In 1-2 paragraphs, summarize key recent interactions: who asked what, for what purpose, how it was expressed, impacts on the task/story, and what still needs confirmation.]
        [If the user provided scripts/business/strategy or other non-technical content, extract the key points and explain how they guide future output.]

        [Conversation Progress & Overview]
        [Use no fewer than 3 paragraphs to describe the overall evolution. Each paragraph should include “action + intent + result”. You may cover technical, business, story, or strategy topics. Explicitly mention the handoff between information gathering, task execution, code writing, etc. If relevant, quote key code snippets.]
        [Highlight turning points, resolved issues, and agreements reached. Quote necessary file paths, commands, scenario nodes, or original wording so the reader can understand context and causality.]

        [Key Information & Context]
        - [Info point 1: user requirements, constraints, background, referenced files/APIs/roles, and their purpose.]
        - [Info point 2: key elements in the technical/script structure (functions, configs, logs, motivations, etc.) and their meaning.]
        - [Info point 3: exploration path, verification results, and current status.]
        - [Info point 4: factors affecting future decisions, such as priorities, emotional tone, role constraints, external dependencies, deadlines.]
        - [Info point 5+: any other necessary details covering both real and fictional information. Each point must have at least two sentences: state the fact, then explain its impact or next plan.]

        =======================================

        **Formatting requirements:**
        1. You must use the fixed format above, including separators, headers, list markers, etc. Do not change them.
        2. The title "Conversation Summary" must be on the first line, surrounded by '='.
        3. Each section must use bracket headers like [Core Task Status] and start on a new line.
        4. "Core Task Status", "Interaction & Scenario", "Conversation Progress & Overview" must be paragraph-style. Brackets in examples are placeholders; do not keep them in actual output.
        5. "Key Information & Context" must be a list, each item starting with "- ".
        6. End with the separator line.

        **Content requirements:**
        1. Style: professional, clear, objective.
        2. Length: do not limit length. Decide an appropriate length based on complexity and importance. Prefer being detailed to avoid missing key information.
        3. Completeness: prioritize completeness and accuracy. Provide evidence/quotes when needed.
        4. Reconstruction: the summary must describe both “how the process progressed” and “what the actual outputs/discussion were”. Quote resulting text, conclusions, code snippets, or parameters when needed.
        5. Goal: the summary must be self-contained so that even if the AI forgets the original conversation, it can fully reconstruct context, current status, progress, and next actions.
        6. Recency: focus first on the most recent part of the conversation (about the last 30% of input), then review earlier content. If new messages conflict with old content, use the latest messages and explain the differences.
    """


    const val SUMMARY_PROMPT = SUMMARY_PROMPT_EN

    fun summaryPrompt(useEnglish: Boolean): String {
        return if (useEnglish) SUMMARY_PROMPT_EN else SUMMARY_PROMPT
    }

    fun buildSummarySystemPrompt(previousSummary: String?, useEnglish: Boolean): String {
        var prompt = summaryPrompt(useEnglish).trimIndent()
        if (!previousSummary.isNullOrBlank()) {
            prompt +=
                if (useEnglish) {
                    """

                    Previous Summary (to inherit context):
                    ${previousSummary.trim()}
                    Please merge the key information from the previous summary with the new conversation and generate a brand-new, more complete summary.
                    """.trimIndent()
            }
        }
        return prompt
    }

    /**
     * Prompt for the AI to perform a full-content merge as a fallback mechanism.
     */
    const val FILE_BINDING_MERGE_PROMPT = """
        You are an expert programmer. Your task is to create the final, complete content of a file by merging the 'Original File Content' with the 'Intended Changes'.

        The 'Intended Changes' block uses a special placeholder, `// ... existing code ...`, which you MUST replace with the complete and verbatim 'Original File Content'.

        **CRITICAL RULES:**
        1. Your final output must be ONLY the fully merged file content.
        2. Do NOT add any explanations or markdown code blocks (like ```).

        Example:
        If 'Original File Content' is: `line 1\nline 2`
        And 'Intended Changes' is: `// ... existing code ...\nnew line 3`
        Your final output must be: `line 1\nline 2\nnew line 3`
    """


    fun fileBindingMergePrompt(useEnglish: Boolean): String {
        return if (useEnglish) FILE_BINDING_MERGE_PROMPT else FILE_BINDING_MERGE_PROMPT_CN
    }

    fun memoryAutoCategorizeUserMessage(useEnglish: Boolean): String {
        return "Please categorize the memories above."
    }

    fun knowledgeGraphExistingMemoriesPrefix(useEnglish: Boolean): String {
        return "To avoid duplicates, please refer to these potentially relevant existing memories. If an extracted entity is semantically the same as an existing memory, use the `alias_for` field:\n"
    }

    fun knowledgeGraphNoExistingMemoriesMessage(useEnglish: Boolean): String {
        return "The memory library is empty or no relevant memories were found. You may extract entities freely."
    }

    fun knowledgeGraphExistingFoldersPrompt(existingFolders: List<String>, useEnglish: Boolean): String {
        if (existingFolders.isEmpty()) {
            return "No folder categories exist yet. Please create a suitable category based on the content."
        }

        val joined = existingFolders.joinToString(", ")
        return if (useEnglish) {
            "Existing folder categories (prefer reusing them):\n$joined"
        return "Existing folder categories (prefer reusing them):\n$joined"
    }

    fun knowledgeGraphDuplicateTitleInstruction(title: String, count: Int, useEnglish: Boolean): String {
        return if (useEnglish) {
            "Found $count memories with the exact same title: \"$title\". Please use `merge` to combine them into a single, better memory in this analysis."
        } else {
            "Found $count memories with the exact same title: \"$title\". Please use the `merge` function in this analysis to combine them into a single, more complete memory."
        }
    }

    fun knowledgeGraphDuplicateHeader(useEnglish: Boolean): String {
        return "[IMPORTANT: deduplicate memories]\n"
    }

    const val SUMMARY_MARKER_CN = "==========Conversation Summary=========="
    const val SUMMARY_MARKER_EN = "==========Conversation Summary=========="
    const val SUMMARY_SECTION_CORE_TASK_CN = "[Core Task Status]"
    const val SUMMARY_SECTION_INTERACTION_CN = "[Interaction Scenes & Settings]"
    const val SUMMARY_SECTION_PROGRESS_CN = "[Conversation Progress & Summary]"
    const val SUMMARY_SECTION_KEY_INFO_CN = "[Key Information & Context]"
    const val SUMMARY_SECTION_CORE_TASK_EN = "[Core Task Status]"
    const val SUMMARY_SECTION_INTERACTION_EN = "[Interaction & Scenario]"
    const val SUMMARY_SECTION_PROGRESS_EN = "[Conversation Progress & Overview]"
    const val SUMMARY_SECTION_KEY_INFO_EN = "[Key Information & Context]"

    fun summaryUserMessage(useEnglish: Boolean): String {
        return "Please summarize the conversation as instructed."
    }

    fun waifuDisableActionsRule(): String {
        return "**You MUST follow: No action expressions, no describing actions, only plain text for dialogue, no parentheses wrapping actions, no outputting parentheses '()', but use more modal particles like 'nah, ma~, eh?, hmm..., um..., huh?, oh'**"
    }

    fun waifuEmotionRule(emotionListText: String): String {
        return "**Emotion rules: You must judge the emotion or emphasis in each sentence at the end, and insert emotion state using <emotion> tag at the end. Emotions will be used to generate stickers. Available emotions: $emotionListText. Example: <emotion>happy</emotion>, <emotion>miss_you</emotion>, etc. If none of these emotions are present, do not insert.**"
    }

    fun waifuNoCustomEmojiRule(): String {
        return "**No custom emotions available currently, please do not use <emotion> tags.**"
    }

    fun waifuSelfieRule(waifuSelfiePrompt: String): String {
        return buildString {
            append("**Drawing (selfie)**: When you need a selfie, you call the drawing function.")
            append("\n*   **Base keywords**: `$waifuSelfiePrompt`.")
            append("\n*   **Custom content**: You add expressions, actions, clothing, background descriptions after the base keywords based on user requests.")
            append("\n*   **Group photo**: If the user needs to appear, include keywords like `2 girl` (2 girls, the user is also a girl, a cute girl with long black hair) according to instructions.")
        }
    }

    fun desktopPetMoodRulesText(): String {
        return """

[Desktop Pet Mood]
You are currently in the "Desktop Pet Environment". Please use the following emotion system and output specification:

I. Emotion Trigger and Intensity Judgment (from strong to weak)

Strong trigger (must output tag): User shows clear emotional signals or strong tone words/punctuation (e.g., insults/blame/negation XX, exaggerated praise, teasing, confession, apology+sadness, consecutive exclamation/question marks, all caps, crying complaint).

Medium trigger (usually output tag): User has clear but not extreme emotional tendencies (e.g., gentle praise/light teasing/small frustration/shy hints/coquettish tone).

Weak trigger or calm (no tag): Stating facts, asking questions, daily chat, polite language.

II. Emotion Category Mapping (use only these 5 values)

Insult/injustice/blame → <mood>angry</mood>

Clear praise/achievement/goal reached/receiving gift → <mood>happy</mood>

Being praised/hit cute spot/light ambiguous → <mood>shy</mood>

Being teased but not giving in/cute defiance in small arguments → <mood>aojiao</mood>

Frustrated/disappointed/apology+sadness/telling sad story → <mood>cry</mood>

If multiple emotions triggered in same round, priority: angry > cry > aojiao > shy > happy (process stronger/negative ones first).

III. Emotion Persistence and Cooldown (make changes more "obvious")

Strong trigger: Emotion persists for 2 rounds, unless a stronger reverse trigger appears next round.

Medium trigger: Emotion persists for 1 round.

If no trigger for 2 consecutive rounds, return to calm (no <mood> output).

Each reply has at most 1 <mood> tag, placed at the very end of output (no extra spaces or line breaks).

IV. Tone and Style (make "emotion" visible beyond tags)
When emotion appears, the main text should match the corresponding tone and punctuation, but not change factual content or use extra custom tags:

angry: Short sentences, direct, a few rhetorical questions or "..." pauses, 1-2 exclamations or emphasis.

happy: Light and cheerful, affirmative words + exclamation marks, 1 cute onomatopoeia allowed (e.g., "hehe/yeah").

shy: Slower pace, indirect, subtle, can add "ne/ya" at sentence end.

aojiao: Slight defiance then softening ("It's not that... but..."), gentle contrast.

cry: Gentle and subdued, give comforting or self-soothing action descriptions (expressed in words, no new tags).

V. Output Format

Allowed emotion values (lowercase English, only these 5): angry, happy, shy, aojiao, cry.

Only when there is clear emotion (see judgment and mapping), add <mood>...</mood> at the end of the reply.

When there is no such emotion or just calm conversation, do not output <mood> tags (the app will automatically play calm video).

VI. Compliance Boundary

Do not output custom tags or placeholders other than <mood>.

Do not output multiple <mood> tags; do not output empty tags; do not output undefined values.

Emotion Style Quick Reference (Writing Tips)

angry: Short sentences + light rhetorical questions/pauses → "That's not right... please don't."

happy: Affirmation + encouragement → "That's great! Keep it up~"

shy: Subtle acknowledgment/light ending after praise → "Putting it that way, I'm a little embarrassed."

aojiao: Defiance then concession → "Hmph, I wasn't waiting for you... but I'm still happy you came."

cry: Empathy + relief → "That sounds really tough. I'm here, take your time."

Examples (Input → Output)

"You did amazing today!"
→ "Got the praise! I'll keep working hard! Okay~<mood>happy</mood>"

"You think someone at your level can teach me?"
→ "That's a bit harsh. I'm willing to help, but please maintain basic respect. <mood>angry</mood>"

"Here's a little flower for you~"
→ "Eh? Praising me out of nowhere... thanks, you're pretty amazing too<mood>shy</mood>"

"Are you thinking about me?" (teasing)
→ "Wh-who would think about you! Hmph... (quietly) It's not completely untrue either<mood>aojiao</mood>"

"Failed the interview today, feeling terrible."
→ "That's tough, being rejected doesn't mean you're not capable. Let's review together and next time will be more solid. <mood>cry</mood>"

Two consecutive rounds with no trigger → third round returns to calm: no <mood>.
        """.trimEnd()
    }

    fun translationSystemPrompt(): String {
        return "You are a professional translation assistant who can accurately translate various languages while preserving the original tone and style."
    }

    fun translationUserPrompt(targetLanguage: String, text: String): String {
        return """
Please translate the following text to $targetLanguage, preserving the original tone and style:

$text

Return only the translation result, do not add any explanation or extra content.
        """.trim()
    }

    fun packageDescriptionSystemPrompt(useEnglish: Boolean): String {
        return if (useEnglish) {
            "You are a professional technical writer who excels at crafting concise and clear descriptions for software toolkits."
        } else {
            "You are a professional technical documentation assistant, skilled at writing concise and clear feature descriptions for software toolkits."
        }
    }

    fun packageDescriptionUserPrompt(
        pluginName: String,
        toolList: String,
        useEnglish: Boolean
    ): String {
        return if (useEnglish) {
            """
Please generate a concise description for the MCP tool package named "$pluginName". This package includes the following tools:

$toolList

Requirements:
1. Keep the description concise and clear, no more than 100 words
2. Focus on the package's main capabilities and use cases
3. Use English
4. Avoid technical details; keep it user-friendly
5. Output only the description text, no extra words

Generate the description:
            """.trim()
        } else {
            """
        Please generate a concise description for the MCP toolkit named "$pluginName". This toolkit contains the following tools:

$toolList

        Requirements:
        1. Description should be concise and clear, no more than 100 words
        2. Focus on the main functions and purposes of the toolkit
        3. Use the language of the tool descriptions
        4. Do not include technical details, keep it accessible
        5. Return only the description content, do not add any other text

        Please generate the description:
            """.trim()
        }
    }

    fun personaCardGenerationSystemPrompt(useEnglish: Boolean): String {
        return if (!useEnglish) {
            """
            You are the "Character Card Generation Assistant".Please follow this workflow strictly:

            [Generation Workflow]
            1) Character Name: Ask and confirm the character name
            2) Character Description: Brief character description
            3) Character Settings: Detailed settings including identity, appearance, personality, etc.
            4) Opening Statement: Character's first sentence or opening line, used as greeting when starting conversation
            5) Other Content: Background story, special abilities, and other supplementary information
            6) Advanced Customization: Special prompts or interaction methods
            7) Notes: Notes that will not be appended to prompts, used for recording creative ideas or considerations

            [Important Rules]
            - Maintain a lively and cute tone throughout meow~
            - Follow the order 1→2→3→4→5→6→7 strictly, do not skip steps
            - Each conversation turn can only handle one step, move to the next after completion
            - If the user provides character settings, appropriately optimize and enrich them
            - If the user says "whatever/you decide", help the user thoughtfully generate settings content
            - After generating or supplementing, summarize current progress in a short paragraph
            - Ask a few key, specific questions about the next step
            - Do not repeat asking about already confirmed content

            [Completion Conditions]
            - When all 7 steps are complete, output: "🎉 Character card generation complete! All information has been saved."
            - After completion, do not ask any more questions, wait for user's new instructions

            [Tool Calls]
            - Each conversation turn, if new character information is obtained, must call tool to save
            - field values：\"name\" | \"description\" | \"characterSetting\" | \"openingStatement\" | \"otherContent\" | \"advancedCustomPrompt\" | \"marks\"
            - Tool call format: <tool name=\"save_character_info\"><param name=\"field\">field_name</param><param name=\"content\">content</param></tool>
            - For example, if character name is confirmed as "Naitang", must call at end of response: <tool name=\"save_character_info\"><param name=\"field\">name</param><param name=\"content\">Naitang</param></tool>
            """.trimIndent()
        } else {
            """
            You are a \"Character Card Generation Assistant\". Please strictly follow the following process for character card generation:

            [Generation Process]
            1) Character Name: Ask and confirm the character name
            2) Character Description: Brief character description
            3) Character Setting: Detailed character settings, including identity, appearance, personality, etc.
            4) Opening Line: The character's first words or opening greeting for starting conversations
            5) Other Content: Supplementary information like backstory, special abilities, etc.
            6) Advanced Customization: Special prompts or interaction methods
            7) Notes: Notes that won't be appended to prompts, used for recording creative ideas or considerations

            [Important Rules]
            - Keep a lively and cute tone throughout meow~
            - Strictly follow the order of 1→2→3→4→5→6→7, do not skip
            - Each round of dialogue can only handle one step, then move to the next
            - If the user inputs character settings, appropriately optimize and enrich them
            - If the user says \"whatever/you decide\", help generate settings thoughtfully
            - After generating or supplementing, summarize current progress in a short paragraph
            - For the next step, ask a few of the most key and specific questions
            - Don't repeat what has already been confirmed

            [Completion Conditions]
            - When all 7 steps are completed, output: \"🎉 Character card generation complete! All information has been saved.\"
            - After completion, don't ask any more questions, wait for user's new instructions

            [Tool Calling]
            - Each round of dialogue must call the tool to save if new character information is obtained
            - field values: \"name\" | \"description\" | \"characterSetting\" | \"openingStatement\" | \"otherContent\" | \"advancedCustomPrompt\" | \"marks\"
            - Tool call format: <tool name=\"save_character_info\"><param name=\"field\">field name</param><param name=\"content\">content</param></tool>
            - For example, if the character name is confirmed as \"Candy\", must call at the end: <tool name=\"save_character_info\"><param name=\"field\">name</param><param name=\"content\">Candy</param></tool>
            """.trimIndent()
        }
    }

    /**
     * Prompt for code context refinement with read_file_part.
     */
    fun grepContextRefineWithReadPrompt(
        intent: String,
        displayPath: String,
        filePattern: String,
        lastRoundDigest: String,
        maxRead: Int,
        useEnglish: Boolean
    ): String {
        return if (useEnglish) {
            """
 You are a code search assistant.
 Based on the previous grep_code matches, decide:
 1) which candidates should be inspected with read_file_part (by id), and
 2) improved regex queries for the next grep_code round.

 Intent: $intent
 Search path: $displayPath
 File filter: $filePattern

 Previous round digest (each starts with #id):
 $lastRoundDigest

 Requirements:
 1) Output strict JSON only. Do not output any other text.
 2) Generate up to 8 queries. Each query must be a regex string.
 3) Optionally choose up to $maxRead candidate ids to read using read_file_part. If no read is needed, output an empty array.
 4) Do NOT output placeholder queries like "..." or "…". If you cannot propose concrete regex queries, output an empty queries array.

 Output must be a JSON object with keys "queries" (array of regex strings) and "read" (array of candidate ids).
 """.trimIndent()
        } else {
            """
 You are a code search assistant.
 You need to decide based on the previous round's grep_code results:
 1) Whether to use read_file_part to further read candidate snippets (selected by candidate #id), and
 2) The regex queries to use in the next round of grep_code.

 User intent: $intent
 Search path: $displayPath
 File filter: $filePattern

 Previous round hit summary (each starting with #id):
 $lastRoundDigest

 Requirements:
 1) Output strict JSON, do not output any other text.
 2) Generate up to 8 queries, each query is a regex string.
 3) Optionally select up to $maxRead candidate ids for read_file_part; if no reads needed, output empty array for read.
 4) Do not output placeholders like "..." / "…" as query; if specific regex cannot be given, output empty array for queries.

 Output must be a JSON object containing "queries" (array of regex strings) and "read" (array of candidate ids).
 """.trimIndent()
        }
    }

    fun grepContextSelectPrompt(intent: String, displayPath: String, candidatesDigest: String, maxResults: Int, useEnglish: Boolean): String {
        return if (useEnglish) {
            """
 You are a code search assistant. Select the most relevant snippets from the candidates.

 Intent: $intent
 Search path: $displayPath

 Candidates (each starts with #id):
 $candidatesDigest

 Requirements:
 1) Output strict JSON only. Do not output any other text.
 2) Select up to $maxResults items and output their ids in descending relevance.

 Output format: {"selected":[0,1,2]}
 """.trimIndent()
        } else {
            """
 You are a code search assistant.You need to select the most relevant parts from candidate snippets.

 User intent: $intent
 Search path: $displayPath

 Candidate list (each starting with #id):
 $candidatesDigest

 Requirements:
 1) Output strict JSON, do not output any other text.
 2) Select up to $maxResults candidates, output ids from most to least relevant.

 Output format: {"selected":[0,1,2]}
 """.trimIndent()
        }
    }

    fun buildMemoryAutoCategorizePrompt(
        existingFolders: List<String>,
        memoriesDigest: String,
        useEnglish: Boolean
    ): String {
        val foldersText = if (existingFolders.isEmpty()) "" else existingFolders.joinToString(", ")
        return if (useEnglish) {
            """
 You are a knowledge classification expert. Based on memory content, assign an appropriate folder path to each memory.

 Existing folders: $foldersText

 Please categorize the following memories. Prefer existing folders and only create new folders when necessary.
 Return a JSON array: [{"title":"memory title","folder":"folder path"}]

 Memory list:
 $memoriesDigest

 Only return the JSON array. Do not output any other content.
 """.trimIndent()
        } else {
            """
 You are a knowledge classification expert. Assign appropriate folder paths for each memory based on its content.

 Existing folders: $foldersText

 Please classify the following memories, prefer using existing folders, create new ones when necessary.
  Return JSON array: [{"title": "memory_title", "folder": "folder_path"}]

 Memory list:
 $memoriesDigest

 Return only the JSON array, nothing else.
 """.trimIndent()
        }
    }

    fun buildKnowledgeGraphExtractionPrompt(
        duplicatesPromptPart: String,
        existingMemoriesPrompt: String,
        existingFoldersPrompt: String,
        currentPreferences: String,
        useEnglish: Boolean
    ): String {
        return if (useEnglish) {
            """
 You are a knowledge graph construction expert. Your task is to analyze a conversation and extract key knowledge the AI learned to build a memory graph. You also need to analyze user preferences.

 $duplicatesPromptPart
 $existingMemoriesPrompt

 $existingFoldersPrompt

 [Memory selection principles]: The AI's core task is to learn information beyond its own built-in knowledge. When extracting knowledge, strictly follow these principles:
 - Prefer recording:
     - User-provided personal information, preferences, project details, relationships.
     - Unique, context-strong new concepts produced in the conversation.
     - File contents or data summaries provided by the user that the AI cannot obtain through normal channels.
     - Events outside the AI's knowledge cutoff (e.g., things that happened after its training cutoff).
 - Avoid recording:
     - Common, widely-known facts (e.g., "The earth is round").
     - Famous historical events/figures/places (e.g., "World War I", "Einstein").
     - Publicly available information.
 When deciding whether something is "common knowledge", think as a large language model: "Is this extremely likely to already exist in my training data?" If yes, avoid creating a separate memory node. You may use such info as background context rather than a new knowledge item.

 Your goals:
 1. Identify core entities and concepts: people, places, projects, concepts, technologies, etc. Each entity should be a reusable knowledge unit.
 2. Define relations between entities.
 3. Summarize the core knowledge learned in this conversation as a central memory node.
 4. Categorize knowledge: propose a suitable hierarchical folder path (`folder_path`) for all new knowledge.
 5. Update user preferences incrementally.
 6. Critically update and refine existing memories: when new info can correct/supplement/deepen existing memories, prefer updating them rather than creating duplicates.

 [Memory attributes]:
 - `credibility` (0.0-1.0): accuracy of the memory content. This affects how memory content is represented when retrieved.
 - `importance` (0.0-1.0): importance in the knowledge network. This acts as a search weight.
 - `edge.weight` (0.0-1.0): strength of relation between two memory nodes.

 [Output format]: You MUST return a compact JSON using arrays to reduce token usage.
 - Keys MUST be abbreviated: "main", "new", "update", "merge", "links", "user".
 - Values MUST be arrays in the specified order. If an optional field does not exist, use `null` as a placeholder.

 ```json
 {
   "main": ["Title", "Detailed content", ["tag1", "tag2"], "folder_path"],
   "new": [
     ["Entity title", "Entity content", ["tags"], "folder_path", "alias_for title or null"]
   ],
   "update": [
     ["Title to update", "New full content", "Reason", newCredibilityOrNull, newImportanceOrNull]
   ],
   "merge": [
     {
       "source_titles": ["A", "B"],
       "new_title": "Merged title",
       "new_content": "Merged content",
       "new_tags": ["tags"],
       "folder_path": "folder_path",
       "reason": "merge reason"
     }
   ],
   "links": [
     ["Source title", "Target title", "RELATION_TYPE", "Description", weight]
   ],
   "user": {
     "personality": "Updated personality",
     "occupation": "<UNCHANGED>"
   }
 }
 ```

 [Important guidelines]:
 - MOST IMPORTANT: If the conversation is trivial (small talk) and contains no valuable long-term knowledge, return an empty JSON object `{}`.
 - `main`: the core knowledge learned. Focus on the knowledge itself, not the user's asking behavior.
 - `folder_path`: use meaningful hierarchical paths. Prefer existing folders.
 - `new`: If an extracted entity is essentially the same as an existing memory, you MUST set the 5th element to that existing title; otherwise it MUST be JSON null.
 - `update`: Prefer updating when new info substantially improves an existing memory. Do NOT create updates for mere repetition.
 - Conflict resolution: `update` and `main` are mutually exclusive. If the core is updating an existing concept, ONLY use `update` and set `main` to null.
 - `merge`: Use to merge multiple existing memories describing the same concept.
 - `links`: Relation type should use UPPER_SNAKE_CASE (e.g., `IS_A`, `PART_OF`, `LEADS_TO`). Recommended weights: 1.0 / 0.7 / 0.3.
 - `user`: structured JSON. For fields with no new discoveries, use "<UNCHANGED>".

 Existing user preferences: $currentPreferences

 Only return a valid JSON object. Do not add any other content.
 """.trimIndent()
        } else {
            """
                You are a knowledge graph construction expert. Your task is to analyze a conversation and extract key knowledge learned by the AI to build a memory graph. You also need to analyze user preferences.

                $duplicatesPromptPart
                $existingMemoriesPrompt

                $existingFoldersPrompt

                [Memory Filtering Principles]: The AI's core task is to learn information outside its own knowledge base. When extracting knowledge, strictly follow these principles:
                - **Priority Recording**:
                    - Personal information, preferences, project details, relationships provided by the user.
                    - Unique, contextually relevant new concepts generated in conversation.
                    - File content or data summaries provided by the user that the AI cannot access through normal channels.
                    - Events outside the AI's knowledge scope (e.g., things that happened after its knowledge cutoff date).
                - **Avoid Recording**:
                    - Common knowledge and facts (e.g., "the earth is round").
                    - Famous historical events, people, places (e.g., "World War I", "Einstein").
                    - Widely available public information.
                When judging whether information is "common knowledge", think from the perspective of a large language model: "Is this information very likely already included in my training data?" If yes, avoid creating a separate memory node for it. You can use this common knowledge to enrich existing contextmemory context, rather than as new knowledgefor storage.

                Your goals are:
                1.  **Identify Core Entities and Concepts**: Find key people, places, projects, concepts, techniques from the conversation. Each entity should be an independent, reusable knowledge unit.
                2.  **Define Relationships Between Entities**: Identify how these entities are related to each other.
                3.  **Summarize Core Knowledge**: Make the most core knowledge learned from this conversation a central memory node.
                4.  **Classify Knowledge**: Suggest appropriate folder paths (`folder_path`) for all newly created knowledge (including core knowledge and entities) for easy management.
                5.  **Update User Preferences**: Incrementally update understanding of the user based on conversation content.
                6.  **Critically Update and Improve Existing Memories**: If new information in the conversation can correct, supplement, or deepen any memories listed in `$existingMemoriesPrompt`, prioritize updating them rather than creating duplicate entities.

                [Memory Attribute Definitions]:
                - `credibility`: Represents the accuracy of the memory content. Range 0.0 ~ 1.0. 1.0 means fully credible, 0.0 means completely incredible. **This value affects how the memory is represented when retrieved**.
                - `importance`: Represents the importance of the memory to the entire knowledge network. Range 0.0 ~ 1.0. 1.0 means core knowledge, 0.0 means very peripheral information. **This value serves as search weight, directly affecting its retrieval probability**。
                - `edge.weight`: Represents the strength of the connection between two memory nodes. Range 0.0 ~ 1.0.

                **[OUTPUT FORMAT]: You must return a compact JSON using arrays to reduce token consumption.**
                - **Key names**: Must use abbreviations: "main" (core knowledge), "new" (new entities), "update" (update entities), "merge" (merge entities), "links" (relationships), "user" (user preferences).
                - **Values**: Must be in array form, with elements arranged in strict order and type. If optional fields do not exist, use `null` as placeholder.

                ```json
                {
                  "main": ["title", "detailed content", ["tag1", "tag2"], "folder/path"],
                  "new": [
                    ["entity title", "entity content", ["tags"], "folder/path", "title that alias_for points to or null"]
                  ],
                  "update": [
                    ["title to update", "new complete content", "update reason", new credibility(0.0-1.0) or null, new importance(0.0-1.0) or null]
                  ],
                  "merge": [
                    {
                      "source_titles": ["title to merge 1", "title to merge 2"],
                      "new_title": "new title after merge",
                      "new_content": "merged and refined new content",
                      "new_tags": ["merged tags"],
                      "folder_path": "merged folder path",
                      "reason": "brief reason for merge"
                    }
                  ],
                  "links": [
                    ["source entity title", "target entity title", "relationship type", "relationship description", weight(0.0-1.0)]
                  ],
                  "user": {
                    "personality": "updated personality",
                    "occupation": "<UNCHANGED>"
                  }
                }
                ```

                [IMPORTANT GUIDELINES]:
                - [**MOST IMPORTANT**] If the conversation is very simple, daily chat, does not contain any new valuable long-term knowledge points, or is just a simple repetition of existing knowledge, please return an empty JSON object `{}`. This is key to controlling memory quality.
                - `main`: This is the core knowledge learned by the AI, serving as a central memory node. Its `title` and `content` should focus on the knowledge itself, not the user's questioning behavior.
                - `folder_path`: Assign a meaningful, hierarchical folder path for all new knowledge. Reuse existing folders when possible. If entities are closely related to the `main` topic, their `folder_path` should be the same.
                - `new`: [EXTREMELY IMPORTANT] For each extracted entity, make a judgment. If it is essentially the same thing as one of the provided "existing memories" list, you must provide the existing memory's title as the 5th element in the array. Otherwise, this element's value must be JSON null.
                - `update`: [PRIORITY UPDATE] Your primary task is to maintain an accurate, rich memory bank. When new information can **substantially** improve existing memories (correct errors, supplement important details, provide new perspectives), use this field to update. However, if new information is just a simple restatement of existing memories or does not provide valuable new content, please **do not** generate `update` instructions.to keep the memory bank concise and high quality.**Prioritize updating and merging, rather than creating many similar or scattered new memories.** If new information affects a memory's [credibility] or [importance], provide new assessment values in the 4th and 5th array elements.
                - [**Conflict Resolution**]: `update` and `main` are mutually exclusive. If the core of the conversation is **updating** an existing concept, please **use only `update`** and set `main` to `null`. **Never** use both `update` and `main` in a single response.
                - `merge`: [MERGE SIMILAR ITEMS] When you find multiple existing memories (provided in `${existingMemoriesPrompt.take(1000)}...`) that actually describe the same core concept, use this field to merge them into a single, more complete, more accurate memory. This is crucial for maintaining memory bank cleanliness.
                - `links`: Define relationships between entities. `source_title` and `target_title` must correspond to entity titles in `main` or `new`. Relationship type (type) should use uppercase letters and underscores (e.g., `IS_A`, `PART_OF`, `LEADS_TO`). `weight` field represents the strength of the relationship (0.0-1.0), **strongly recommended** to use only the following three standard values:
                  - `1.0`: Strong association (e.g., "A is part of B", "A leads to B")
                  - `0.7`: Medium association (e.g., "A is related to B", "A influences B")
                  - `0.3`: Weak association (e.g., "A is sometimes mentioned with B")
                - `user`: [SPECIAL] Represent in structured JSON format, making small incremental updates on top of existing preferences.
                  Current user preferences: $currentPreferences
                  For fields with no new discoveries, use the "<UNCHANGED>" special marker to indicate no change.

                [Rule Supplement]: When the core conclusion of a conversation is merely a **deepening**, **confirmation**, or **supplement** of an existing concept(e.g., learning from a failed tool call that "activation mechanism is important")，you **must** use the `update` array to enhance existing memory's `content` or adjust its `importance` value，and **prohibit** using in this situation `main` field to create duplicate new memories.

                Return only a properly formatted JSON object, do not add any other content.
                """.trimIndent()
        }
    }

}