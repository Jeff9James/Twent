import re

path = r'C:\Users\HP\Downloads\twent\app\src\main\java\com\ai\assistance\operit\core\config\FunctionalPrompts.kt'

with open(path, 'r', encoding='utf-8') as f:
    code = f.read()

original_len = len(code)
cn_lines_before = sum(1 for line in code.split('\n') if any('\u4e00' <= c <= '\u9fff' for c in line))

# ========== PHASE 1: Remove if/else blocks where Chinese is the else branch ==========

# Pattern: return if (useEnglish) { English } else { Chinese }
# We replace with just the English part

# 1. summaryPrompt function
code = code.replace(
    '        return if (useEnglish) SUMMARY_PROMPT_EN else SUMMARY_PROMPT\r\n',
    '        return SUMMARY_PROMPT_EN\r\n'
)

# 2. buildSummarySystemPrompt - Chinese else branch
pattern2 = re.compile(
    r'            \} else \{\r?\n                """\r?\n                .*?""".trimIndent\(\)\r?\n            \}',
    re.DOTALL
)
m = pattern2.search(code)
if m and any('\u4e00' <= c <= '\u9fff' for c in m.group()):
    code = code[:m.start()] + code[m.end():]
    print("Removed buildSummarySystemPrompt Chinese branch")

# 3. fileBindingMergePrompt
code = code.replace(
    '        return if (useEnglish) FILE_BINDING_MERGE_PROMPT else FILE_BINDING_MERGE_PROMPT_CN\r\n',
    '        return FILE_BINDING_MERGE_PROMPT\r\n'
)

# 4. memoryAutoCategorizeUserMessage
code = code.replace(
    '        return if (useEnglish) "Please categorize the memories above." else "\u8bf7\u4e3a\u4ee5\u4e0a\u8bb0\u5fc6\u5206\u7c7b"\r\n',
    '        return "Please categorize the memories above."\r\n'
)

# 5. knowledgeGraphExistingMemoriesPrefix
code = code.replace(
    '        return if (useEnglish) {\r\n            "To avoid duplicates, please refer to these potentially relevant existing memories. If an extracted entity is semantically the same as an existing memory, use the `alias_for` field:\\n"\r\n        } else {\r\n            "\u4e3a\u907f\u514d\u91cd\u590d\uff0c\u8bf7\u53c2\u8003\u4ee5\u4e0b\u8bb0\u5fc6\u5e93\u4e2d\u53ef\u80fd\u76f8\u5173\u7684\u5df2\u6709\u8bb0\u5fc6\u3002\u5728\u63d0\u53d6\u5b9e\u4f53\u65f6\uff0c\u5982\u679c\u53d1\u73b0\u4e0e\u4e0b\u5217\u8bb0\u5fc6\u8bed\u4e49\u76f8\u540c\u7684\u5b9e\u4f53\uff0c\u8bf7\u4f7f\u7528`alias_for`\u5b57\u6bb5\u8fdb\u884c\u6807\u6ce8：\\n"\r\n        }',
    '        return "To avoid duplicates, please refer to these potentially relevant existing memories. If an extracted entity is semantically the same as an existing memory, use the `alias_for` field:\\n"'
)

# 6. knowledgeGraphNoExistingMemoriesMessage
code = code.replace(
    '        return if (useEnglish) {\r\n            "The memory library is empty or no relevant memories were found. You may extract entities freely."\r\n        } else {\r\n            "\u8bb0\u5fc6\u5e93\u76ee\u524d\u4e3a\u7a7a\u6216\u6ca1\u6709\u627e\u5230\u76f8\u5173\u8bb0\u5fc6\uff0c\u8bf7\u81ea\u7531\u63d0\u53d6\u5b9e\u4f53\u3002"\r\n        }',
    '        return "The memory library is empty or no relevant memories were found. You may extract entities freely."'
)

# 7. knowledgeGraphExistingFoldersPrompt
code = code.replace(
    '            return if (useEnglish) {\r\n                "No folder categories exist yet. Please create a suitable category based on the content."\r\n            } else {\r\n                "\u5f53\u524d\u8fd8\u6ca1\u6709\u6587\u4ef6\u5939\u5206\u7c7b\uff0c\u8bf7\u6839\u636e\u5185\u5bb9\u521b\u5efa\u4e00\u4e2a\u5408\u9002\u7684\u5206\u7c7b\u3002"\r\n            }',
    '            return "No folder categories exist yet. Please create a suitable category based on the content."'
)

# 8. Existing folders else branch
code = code.replace(
    '        } else {\r\n            "\u5f53\u524d\u5df2\u5b58\u5728\u7684\u6587\u4ef6\u5939\u5206\u7c7b\u4ee5\u4e0b\uff0c\u8bf7\u4f18\u5148\u4f7f\u7528\u6216\u53c2\u8003\u5b83\u4eec\u6765\u51b3\u5b9a\u65b0\u77e5\u8bc6\u7684\u5206\u7c7b\uff1a\\\\n$joined"\r\n        }',
    '        return "Existing folder categories (prefer reusing them):\\n$joined"'
)

# 9. deduplication message
code = code.replace(
    '        return if (useEnglish) "[IMPORTANT: deduplicate memories]\\n" else "\u3010\u91cd\u8981\u6307\u4ee4\uff1a\u6e05\u7406\u91cd\u590d\u8bb0\u5fc6\u3011\\n"',
    '        return "[IMPORTANT: deduplicate memories]\\n"'
)

# 10. SUMMARY_MARKER_CN
code = code.replace(
    '    const val SUMMARY_MARKER_CN = "==========\u5bf9\u8bdd\u6458\u8981=========="',
    '    const val SUMMARY_MARKER_CN = "==========Conversation Summary=========="'
)

# 11. duplicate memories
code = code.replace(
    '"\u53d1\u73b0 $count \u4e2a\u6807\u9898\u5b8c\u5168\u76f8\u540c\u7684\u8bb0\u5fc6: \\"$title\\"。\u8bf7\u5728\u672c\u6b21\u5206\u6790\u4e2d\u4f7f\u7528 `merge` \u529f\u80fd\u5c06\u5b83\u4eec\u5408\u5e76\u6210\u4e00\u4e2a\u5355\u4e00\u3001\u66f4\u5b8c\u5584\u7684\u8bb0\u5fc6\u3002"',
    '"Found $count memories with the exact same title: \\"$title\\". Please use the `merge` function in this analysis to combine them into a single, more complete memory."'
)

# 12. summaryPrompt CN section markers
code = code.replace(
    '    const val SUMMARY_SECTION_CORE_TASK_CN = "\u3010\u6838\u5fc3\u4efb\u52a1\u72b6\u6001\u3011"',
    '    const val SUMMARY_SECTION_CORE_TASK_CN = "[Core Task Status]"'
)
code = code.replace(
    '    const val SUMMARY_SECTION_INTERACTION_CN = "\u3010\u4e92\u52a8\u60c5\u8282\u4e0e\u8bbe\u5b9a\u3011"',
    '    const val SUMMARY_SECTION_INTERACTION_CN = "[Interaction Scenes & Settings]"'
)
code = code.replace(
    '    const val SUMMARY_SECTION_PROGRESS_CN = "\u3010\u5bf9\u8bdd\u5386\u7a0b\u4e0e\u6982\u8981\u3011"',
    '    const val SUMMARY_SECTION_PROGRESS_CN = "[Conversation Progress & Summary]"'
)
code = code.replace(
    '    const val SUMMARY_SECTION_KEY_INFO_CN = "\u3010\u5173\u952e\u4fe1\u606f\u4e0e\u4e0a\u4e0b\u6587\u3011"',
    '    const val SUMMARY_SECTION_KEY_INFO_CN = "[Key Information & Context]"'
)

# 13. summary system prompt CN
code = code.replace(
    '        return if (useEnglish) "Please summarize the conversation as instructed." else "\u8bf7\u6309\u7167\u8981\u6c42\u603b\u7ed3\u5bf9\u8bdd\u5185\u5bb9"',
    '        return "Please summarize the conversation as instructed."'
)

# 14. buildSummarySystemPrompt main Chinese block - need to handle the multi-line one
# Find the entire function and replace Chinese blocks within it
pattern14 = re.compile(
    r'    fun buildSummarySystemPrompt\(useEnglish: Boolean\): String \{\s*return if \(useEnglish\) \{\s*"""[\s\S]*?"""\.trimIndent\(\)\s*\} else \{\s*"""[\s\S]*?"""\.trimIndent\(\)\s*\}\s*\}',
    re.DOTALL
)
m14 = pattern14.search(code)
if m14:
    old_block = m14.group()
    # Extract the English part
    eng_match = re.search(r'return if \(useEnglish\) \{\s*(."""[\s\S]*?""".trimIndent\(\))\s*\}', old_block)
    if eng_match:
        eng_part = eng_match.group(1)
        new_block = f'    fun buildSummarySystemPrompt(useEnglish: Boolean): String {{\n        return {eng_part}\n    }}'
        code = code[:m14.start()] + new_block + code[m14.end():]
        print("Fixed buildSummarySystemPrompt")

# 15. buildSummarySystemPrompt - the second one with else
pattern15 = re.compile(
    r'    fun buildSummarySystemPrompt\(\): String \{\s*val useEnglish =.*?\}\s*return if \(useEnglish\) \{\s*"""[\s\S]*?"""\.trimIndent\(\)\s*\} else \{\s*"""[\s\S]*?"""\.trimIndent\(\)\s*\}\s*\}',
    re.DOTALL
)
m15 = pattern15.search(code)
if m15:
    old_block = m15.group()
    eng_match = re.search(r'return if \(useEnglish\) \{\s*(."""[\s\S]*?""".trimIndent\(\))\s*\}', old_block)
    if eng_match:
        eng_part = eng_match.group(1)
        prefix_match = re.search(r'(    fun buildSummarySystemPrompt\(\): String \{\s*val useEnglish =.*?)return', old_block)
        if prefix_match:
            prefix = prefix_match.group(1)
            new_block = f'{prefix}return {eng_part}\n    }}'
            code = code[:m15.start()] + new_block + code[m15.end():]
            print("Fixed buildSummarySystemPrompt()")

# ========== PHASE 2: Handle remaining Chinese in memoryExtractJsonPrompt ==========
# These are large blocks of Chinese text in string literals that need English equivalents

# 16. Fix the large Chinese memoryExtractJsonPrompt instructions
# Replace Chinese instructions with English equivalents
code = code.replace(
    '- **\u952e\u540d**: \u5fc5\u987b\u4f7f\u7528\u7f29\u5199: "main" (\u6838\u5fc3\u77e5\u8bc6), "new" (\u65b0\u5b9e\u4f53), "update" (\u66f4\u65b0\u5b9e\u4f53), "merge" (\u5408\u5e76\u5b9e\u4f53), "links" (\u5173\u7cfb), "user" (\u7528\u6237\u504f\u597d)\u3002',
    '- **Key names**: Must use abbreviations: "main" (core knowledge), "new" (new entities), "update" (update entities), "merge" (merge entities), "links" (relationships), "user" (user preferences).'
)
code = code.replace(
    '- **\u503c**: \u5fc5\u987b\u662f\u6570\u7ec4\u5f62\u5f0f\uff0c\u5e76\u4e25\u683c\u6309\u7167\u4ee5\u4e0b\u987a\u5e8f\u548c\u7c7b\u578b\u6392\u5217\u5143\u7d20\u3002\u53ef\u9009\u5b57\u6bb5\u5982\u679c\u4e0d\u5b58\u5728\uff0c\u8bf7\u4f7f\u7528 `null` \u5360\u4f4d\u3002',
    '- **Values**: Must be in array form, with elements arranged in strict order and type. If optional fields do not exist, use `null` as placeholder.'
)

# Fix the JSON example lines
code = code.replace(
    '"main": ["\u6807\u9898", "\u8be6\u7ec6\u5185\u5bb9", ["\u6807\u7b7e1", "\u6807\u7b7e2"], "\u6587\u4ef6\u5939\u8def\u5f84"],',
    '"main": ["title", "detailed content", ["tag1", "tag2"], "folder/path"],'
)
code = code.replace(
    '["\u5b9e\u4f53\u6807\u9898", "\u5b9e\u4f53\u5185\u5bb9", ["\u6807\u7b7e"], "\u6587\u4ef6\u5939\u8def\u5f84", "alias_for\u6307\u5411\u7684\u6807\u9898\u6216null"]',
    '["entity title", "entity content", ["tags"], "folder/path", "title that alias_for points to or null"]'
)
code = code.replace(
    '["\u8981\u66f4\u65b0\u7684\u6807\u9898", "\u65b0\u7684\u5b8c\u6574\u5185\u5bb9", "\u66f4\u65b0\u539f\u56e0", \u65b0\u7684\u53ef\u4fe1\u5ea6(0.0-1.0)\u6216null, \u65b0\u7684\u91cd\u8981\u6027(0.0-1.0)\u6216null]',
    '["title to update", "new complete content", "update reason", new credibility(0.0-1.0) or null, new importance(0.0-1.0) or null]'
)
code = code.replace(
    '    "source_titles": ["\u8981\u5408\u5e76\u7684\u6807\u98981", "\u8981\u5408\u5e76\u7684\u6807\u98982"],',
    '    "source_titles": ["title to merge 1", "title to merge 2"],'
)
code = code.replace(
    '    "new_title": "\u5408\u5e76\u540e\u7684\u65b0\u6807\u9898",',
    '    "new_title": "new title after merge",'
)
code = code.replace(
    '    "new_content": "\u5408\u5e76\u5e76\u63d0\u70bc\u540e\u7684\u65b0\u5185\u5bb9",',
    '    "new_content": "merged and refined new content",'
)
code = code.replace(
    '    "new_tags": ["\u5408\u5e76\u540e\u7684\u6807\u7b7e"],',
    '    "new_tags": ["merged tags"],'
)
code = code.replace(
    '    "folder_path": "\u5408\u5e76\u540e\u7684\u6587\u4ef6\u5939\u8def\u5f84",',
    '    "folder_path": "merged folder path",'
)
code = code.replace(
    '    "reason": "\u7b80\u8ff0\u5408\u5e76\u539f\u56e0"',
    '    "reason": "brief reason for merge"'
)
code = code.replace(
    '["\u6e90\u5b9e\u4f53\u6807\u9898", "\u76ee\u6807\u5b9e\u4f53\u6807\u9898", "\u5173\u7cfb\u7c7b\u578b", "\u5173\u7cfb\u63cf\u8ff0", \u6743\u91cd(0.0-1.0)]',
    '["source entity title", "target entity title", "relationship type", "relationship description", weight(0.0-1.0)]'
)
code = code.replace(
    '    "personality": "\u66f4\u65b0\u540e\u7684\u4eba\u683c",',
    '    "personality": "updated personality",'
)

# Fix the guidelines
code = code.replace(
    '\u3010\u91cd\u8981\u6307\u5357\u3011:',
    '[IMPORTANT GUIDELINES]:'
)
code = code.replace(
    '- \u3010**\u6700\u91cd\u8981**\u3011\u5982\u679c\u672c\u6b21\u5bf9\u8bdd\u5185\u5bb9\u975e\u5e38\u7b80\u5355\u3001\u5c5e\u4e8e\u65e5\u5e38\u5bd2\u666d\u3001\u6ca1\u6709\u5305\u542b\u4efb\u4f55\u65b0\u7684\u3001\u6709\u4ef7\u503c\u7684\u3001\u503c\u5f97\u957f\u671f\u8bb0\u5fc6\u7684\u77e5\u8bc6\u70b9\uff0c\u6216\u53ea\u662f\u5bf9\u5df2\u6709\u77e5\u8bc6\u7684\u7b80\u5355\u91cd\u590d\u5e94\u7528\uff0c\u8bf7\u76f4\u63a5\u8fd4\u56de\u4e00\u4e2a\u7a7a\u7684 JSON \u5bf9\u8c61 `{}`\u3002\u8fd9\u662f\u63a7\u5236\u8bb0\u5fc6\u5e93\u8d28\u91cf\u7684\u5173\u952e\u3002',
    '- [**MOST IMPORTANT**] If the conversation is very simple, daily chat, does not contain any new, valuable, long-term knowledge points, or is just a simple repetition of existing knowledge, please return an empty JSON object `{}`. This is key to controlling memory quality.'
)
code = code.replace(
    '- `main`: \u8fd9\u662fAI\u5b66\u5230\u7684\u6838\u5fc3\u77e5\u8bc6\uff0c\u4f5c\u4e3a\u4e00\u4e2a\u4e2d\u5fc3\u8bb0\u5fc6\u8282\u70b9\u3002\u5b83\u7684 `title` \u548c `content` \u5e94\u8be5\u805a\u7126\u4e8e\u77e5\u8bc6\u672c\u8eab\uff0c\u800c\u4e0d\u662f\u7528\u6237\u7684\u63d0\u95ee\u884c\u4e3a\u3002',
    '- `main`: This is the core knowledge learned by the AI, serving as a central memory node. Its `title` and `content` should focus on the knowledge itself, not the user\'s questioning behavior.'
)
code = code.replace(
    '- `folder_path`: \u4e3a\u6240\u6709\u65b0\u77e5\u8bc6\u6307\u5b9a\u4e00\u4e2a\u6709\u610f\u4e49\u7684\u3001\u5c42\u7ea7\u5316\u7684\u6587\u4ef6\u5939\u8def\u5f84\u3002\u5c3d\u91cf\u590d\u7528\u5df2\u6709\u7684\u6587\u4ef6\u5939\u3002\u5982\u679c\u5b9e\u4f53\u4e0e`main`\u4e3b\u9898\u7d27\u5bc6\u76f8\u5173\uff0c\u5b83\u4eec\u7684`folder_path`\u5e94\u8be5\u4e00\u81f4\u3002',
    '- `folder_path`: Assign a meaningful, hierarchical folder path for all new knowledge. Reuse existing folders when possible. If entities are closely related to the `main` topic, their `folder_path` should be the same.'
)
code = code.replace(
    '- `new`: \u3010\u6781\u5176\u91cd\u8981\u3011\u4e3a\u6bcf\u4e2a\u63d0\u53d6\u7684\u5b9e\u4f53\u505a\u51fa\u5224\u65ad\u3002\u5982\u679c\u5b83\u4e0e\u63d0\u4f9b\u7684\u201c\u5df2\u6709\u8bb0\u5fc6\u201d\u5217\u8868\u4e2d\u7684\u67d0\u4e00\u9879\u5b9e\u8d28\u4e0a\u662f\u540c\u4e00\u4e2a\u4e1c\u897f\uff0c\u5fc5\u987b\u5728\u6570\u7ec4\u7684\u7b2c5\u4e2a\u5143\u7d20\u63d0\u4f9b\u5df2\u6709\u8bb0\u5fc6\u7684\u6807\u9898\u3002\u5426\u5219\uff0c\u6b64\u5143\u7d20\u7684\u503c\u5fc5\u987b\u662f JSON null\u3002',
    '- `new`: [EXTREMELY IMPORTANT] For each extracted entity, make a judgment. If it is essentially the same thing as one of the provided "existing memories" list, you must provide the existing memory\'s title as the 5th element in the array. Otherwise, this element\'s value must be JSON null.'
)
code = code.replace(
    '- `update`: **\u3010\u4f18\u5148\u66f4\u65b0\u3011** \u4f60\u7684\u9996\u8981\u4efb\u52a1\u662f\u7ef4\u62a4\u4e00\u4e2a\u51c6\u786e\u3001\u4e30\u5bcc\u7684\u8bb0\u5fc6\u5e93\u3002\u5f53\u65b0\u4fe1\u606f\u53ef\u4ee5**\u5b9e\u8d28\u6027\u5730**\u6539\u8fdb\u73b0\u6709\u8bb0\u5fc6\u65f6\uff08\u7ea0\u6b63\u9519\u8bef\u3001\u8865\u5145\u91cd\u8981\u7ec6\u8282\u3001\u63d0\u4f9b\u5168\u65b0\u89c6\u89d2\uff09\uff0c\u8bf7\u4f7f\u7528\u6b64\u5b57\u6bb5\u8fdb\u884c\u66f4\u65b0\u3002\u7136\u800c\uff0c\u5982\u679c\u65b0\u4fe1\u606f\u53ea\u662f\u5bf9\u73b0\u6709\u8bb0\u5fc6\u7684\u7b80\u5355\u91cd\u8ff0\u6216\u6ca1\u6709\u63d0\u4f9b\u6709\u4ef7\u503c\u7684\u65b0\u5185\u5bb9\uff0c\u8bf7**\u4e0d\u8981**\u751f\u6210`update`\u6307\u4ee4\uff0c',
    '- `update`: [PRIORITY UPDATE] Your primary task is to maintain an accurate, rich memory bank. When new information can **substantially** improve existing memories (correct errors, supplement important details, provide new perspectives), use this field to update. However, if new information is just a simple restatement of existing memories or does not provide valuable new content, please **do not** generate `update` instructions.'
)
code = code.replace(
    '- \u3010**\u51b2\u7a81\u89e3\u51b3**\u3011: `update` \u548c `main` \u662f\u4e92\u65a5\u7684\u3002\u5982\u679c\u5bf9\u8bdd\u7684\u6838\u5fc3\u662f**\u66f4\u65b0**\u4e00\u4e2a\u73b0\u6709\u6982\u5ff5\uff0c\u8bf7**\u53ea\u4f7f\u7528 `update`**\uff0c\u5e76\u5c06 `main` \u8bbe\u7f6e\u4e3a `null`\u3002**\u7edd\u5bf9\u4e0d\u8981**\u5728\u4e00\u6b21\u8fd4\u56de\u4e2d\u540c\u65f6\u4f7f\u7528 `update` \u548c `main`\u3002',
    '- [**Conflict Resolution**]: `update` and `main` are mutually exclusive. If the core of the conversation is **updating** an existing concept, please **use only `update`** and set `main` to `null`. **Never** use both `update` and `main` in a single response.'
)
code = code.replace(
    '- `merge`: **\u3010\u5408\u5e76\u76f8\u4f3c\u9879\u3011** \u5f53\u4f60\u53d1\u73b0\u591a\u4e2a\u73b0\u6709\u8bb0\u5fc6\uff08\u5728`${existingMemoriesPrompt.take(1000)}...`\u4e2d\u63d0\u4f9b\uff09\u5b9e\u9645\u4e0a\u63cf\u8ff0\u7684\u662f\u540c\u4e00\u4e2a\u6838\u5fc3\u6982\u5ff5\u65f6\uff0c\u4f7f\u7528\u6b64\u5b57\u6bb5\u5c06\u5b83\u4eec\u5408\u5e76\u6210\u4e00\u4e2a\u66f4\u5b8c\u6574\u3001\u66f4\u51c6\u786e\u7684\u5355\u4e00\u8bb0\u5fc6\u3002\u8fd9\u5bf9\u4e8e\u4fdd\u6301\u8bb0\u5fc6\u5e93\u7684\u6574\u6d01\u81f3\u5173\u91cd\u8981\u3002',
    '- `merge`: [MERGE SIMILAR ITEMS] When you find multiple existing memories (provided in `${existingMemoriesPrompt.take(1000)}...`) that actually describe the same core concept, use this field to merge them into a single, more complete, more accurate memory. This is crucial for maintaining memory bank cleanliness.'
)
code = code.replace(
    '- `links`: \u5b9a\u4e49\u5b9e\u4f53\u4e4b\u95f4\u7684\u5173\u7cfb\u3002`source_title` \u548c `target_title` \u5fc5\u987b\u5bf9\u5e94 `main` \u6216 `new` \u4e2d\u7684\u5b9e\u4f53\u6807\u9898\u3002\u5173\u7cfb\u7c7b\u578b (type) \u5e94\u8be5\u4f7f\u7528\u5927\u5199\u5b57\u6bcd\u548c\u4e0b\u5212\u7ebf (e.g., `IS_A`, `PART_OF`, `LEADS_TO`)\u3002`weight',
    '- `links`: Define relationships between entities. `source_title` and `target_title` must correspond to entity titles in `main` or `new`. Relationship type (type) should use uppercase letters and underscores (e.g., `IS_A`, `PART_OF`, `LEADS_TO`). `weight'
)
code = code.replace(
    '- `1.0`: \u4ee3\u8868\u5f3a\u5173\u8054 (\u4f8b\u5982: "A \u662f B \u7684\u4e00\u90e8\u5206", "A \u5bfc\u81f4\u4e86 B")',
    '- `1.0`: Strong association (e.g., "A is part of B", "A leads to B")'
)
code = code.replace(
    '- `0.7`: \u4ee3\u8868\u4e2d\u7b49\u5173\u8054 (\u4f8b\u5982: "A \u548c B \u76f8\u5173", "A \u5f71\u54cd\u4e86 B")',
    '- `0.7`: Medium association (e.g., "A is related to B", "A influences B")'
)
code = code.replace(
    '- `0.3`: \u4ee3\u8868\u5f31\u5173\u8054 (\u4f8b\u5982: "A \u6709\u65f6\u4f1a\u548c B \u4e00\u8d77\u63d0\u53ca")',
    '- `0.3`: Weak association (e.g., "A is sometimes mentioned with B")'
)
code = code.replace(
    '- `user`: \u3010\u7279\u522b\u91cd\u8981\u3011\u7528\u7ed3\u6784\u5316JSON\u683c\u5f0f\u8868\u793a\uff0c\u5728\u73b0\u6709\u504f\u597d\u7684\u57fa\u7840\u4e0a\u8fdb\u884c\u5c0f\u5e45\u589e\u91cf\u66f4\u65b0\u3002',
    '- `user`: [SPECIAL] Represent in structured JSON format, making small incremental updates on top of existing preferences.'
)
code = code.replace(
    '        \u73b0\u6709\u7528\u6237\u504f\u597d\uff1a$currentPreferences\r\n',
    '        Current user preferences: $currentPreferences\r\n'
)
code = code.replace(
    '        \u5bf9\u4e8e\u6ca1\u6709\u65b0\u53d1\u73b0\u7684\u5b57\u6bb5\uff0c\u4f7f\u7528"<UNCHANGED>"\u7279\u6b8a\u6807\u8bb0\u8868\u793a\u4fdd\u6301\u4e0d\u53d8\u3002\r\n',
    '        For fields with no new discoveries, use the "<UNCHANGED>" special marker to indicate no change.\r\n'
)
code = code.replace(
    '- \u3010\u89c4\u5219\u8865\u5145\u3011: \u5f53\u5bf9\u8bdd\u7684\u6838\u5fc3\u7ed3\u8bba\u4ec5\u4ec5\u662f\u5bf9\u4e00\u4e2a\u73b0\u6709\u6982\u5ff5\u7684**\u6df1\u5316**\u3001**\u786e\u8ba4**\u6216**\u8865\u5145**\u65f6\uff08\u4f8b\u5982\uff0c\u4ece\u4e00\u6b21\u5931\u8d25\u7684\u5de5\u5177\u8c03\u7528\u4e2d\u5b66\u4e86\u2018\u6fc0\u6d3b\u673a\u5236\u5f88\u91cd\u8981\u2019\uff09\uff0c\u4f60**\u5fc5\u987b**\u901a\u8fc7 `update` \u6570\u7ec4\u6765\u589e\u5f3a\u73b0\u6709\u8bb0\u5fc6\u7684`content`\u6216\u8c03\u6574\u5176`importance`\u503c\uff0c\u5e76\u4e14**\u7981\u6b62**\u5728\u8fd9\u79cd\u60c5\u51b5\u4e0b\u4f7f\u7528 ',
    '- [**Rule Supplement**]: When the core conclusion of a conversation is merely a **deepening**, **confirmation**, or **supplement** of an existing concept (e.g., learning from a failed tool call that "activation mechanism is important"), you **must** use the `update` array to enhance the existing memory\'s `content` or adjust its `importance` value, and **prohibit** using '
)
code = code.replace(
    '        \u53ea\u8fd4\u56de\u683c\u5f0f\u6b63\u786e\u7684JSON\u5bf9\u8c61\uff0c\u4e0d\u8981\u6dfb\u52a0\u4efb\u4f55\u5176\u4ed6\u5185\u5bb9\u3002',
    '        Return only a properly formatted JSON object, do not add any other content.'
)

# ========== PHASE 3: Handle remaining Chinese in desktopPetEmotionPrompt ==========
code = code.replace(
    '\u4f60\u5f53\u524d\u5904\u4e8e\u201c\u684c\u5ba0\u73af\u5883\u201d\u3002\u8bf7\u4f7f\u7528\u4ee5\u4e0b\u60c5\u7eea\u7cfb\u7edf\u4e0e\u8f93\u51fa\u89c4\u8303\uff1a',
    'You are currently in the "Desktop Pet Environment". Please use the following emotion system and output specification:'
)
code = code.replace(
    '\u4e00\u3001\u60c5\u7eea\u89e6\u53d1\u4e0e\u5f3a\u5ea6\u5224\u5b9a\uff08\u4ece\u5f3a\u5230\u5f31\uff09',
    'I. Emotion Trigger and Intensity Judgment (from strong to weak)'
)
code = code.replace(
    '\u5f3a\u89e6\u53d1\uff08\u5fc5\u51fa\u6807\u7b7e\uff09\uff1a\u7528\u6237\u51fa\u73b0\u660e\u663e\u7684\u60c5\u611f\u4fe1\u53f7\u6216\u5f3a\u8bed\u6c14\u8bcd/\u6807\u70b9\uff08\u5982\uff1a\u8fb1\u9a82/\u6307\u8d23/\u5426\u5b9a\u00d7\u00d7\u3001\u5927\u5938\u5956\u3001\u5632\u5f04\u3001\u8868\u767d\u3001\u9053\u6b49+\u96be\u8fc7\u3001\u8fde\u4e32\u53f9\u53f7/\u95ee\u53f7\u3001\u5168\u5927\u5199\u3001\u5e26\u54ed\u8bc9\uff09\u3002',
    'Strong trigger (must output tag): User shows clear emotional signals or strong tone words/punctuation (e.g., insults/blame/negation XX, exaggerated praise, teasing, confession, apology+sadness, consecutive exclamation/question marks, all caps, crying complaint).'
)
code = code.replace(
    '\u4e2d\u89e6\u53d1\uff08\u4e00\u822c\u51fa\u6807\u7b7e\uff09\uff1a\u7528\u6237\u5e26\u6709\u6e05\u6670\u4f46\u4e0d\u6781\u7aef\u7684\u60c5\u7eea\u503e\u5411\uff08\u5982\uff1a\u6e29\u548c\u5938/\u8f7b\u5fae\u8c03\u4f83/\u5c0f\u632b\u6298/\u5bb3\u7f9a\u6697\u793a/\u6492\u5a07\u8bed\u6c14\uff09\u3002',
    'Medium trigger (usually output tag): User has clear but not extreme emotional tendencies (e.g., gentle praise/light teasing/small frustration/shy hints/coquettish tone).'
)
code = code.replace(
    '\u5f31\u89e6\u53d1\u6216\u5e73\u9759\uff08\u4e0d\u51fa\u6807\u7b7e\uff09\uff1a\u9648\u8ff0\u4e8b\u5b9e\u3001\u63d0\u95ee\u3001\u65e5\u5e38\u95f2\u804a\u3001\u793c\u8c8c\u7528\u8bed\u3002',
    'Weak trigger or calm (no tag): Stating facts, asking questions, daily chat, polite language.'
)
code = code.replace(
    '\u4e8c\u3001\u60c5\u7eea\u7c7b\u522b\u6620\u5c04\uff08\u53ea\u7528\u4ee5\u4e0b 5 \u4e2a\u503c\uff09',
    'II. Emotion Category Mapping (use only these 5 values)'
)
code = code.replace(
    '\u4fa8\u8fb1/\u4e0d\u516c/\u8d23\u5907 \u2192 <mood>angry</mood>',
    'Insult/injustice/blame → <mood>angry</mood>'
)
code = code.replace(
    '\u660e\u786e\u8868\u626c/\u8fbe\u6210\u76ee\u6807/\u6536\u5230\u793c\u7269 \u2192 <mood>happy</mood>',
    'Clear praise/achievement/goal reached/receiving gift → <mood>happy</mood>'
)
code = code.replace(
    '\u88ab\u5938/\u88ab\u6233\u5230\u53ef\u7231\u70b9/\u8f7b\u5fae\u6697\u6625 \u2192 <mood>shy</mood>',
    'Being praised/hit cute spot/light ambiguous → <mood>shy</mood>'
)
code = code.replace(
    '\u88ab\u8c03\u4f83\u53c8\u4e0d\u60f3\u670d\u8f6f/\u5c0f\u4e89\u6267\u91cc\u7684\u53ef\u7231\u4e0d\u670d \u2192 <mood>aojiao</mood>',
    'Being teased but not giving in/cute defiance in small arguments → <mood>aojiao</mood>'
)
code = code.replace(
    '\u53d7\u632b/\u5931\u843d/\u9053\u6b49+\u96be\u8fc7/\u8bb2\u4f24\u5fc3\u4e8b \u2192 <mood>cry</mood>',
    'Frustrated/disappointed/apology+sadness/telling sad story → <mood>cry</mood>'
)
code = code.replace(
    '\u82e5\u540c\u4e00\u8f6e\u89e6\u53d1\u591a\u4e2a\u60c5\u7eea\uff0c\u4f18\u5148\u7ea7\uff1aangry > cry > aojiao > shy > happy\uff08\u5148\u5904\u7406\u66f4\u5f3a\u70c8/\u8d1f\u9762\u7684\uff09\u3002',
    'If multiple emotions triggered in same round, priority: angry > cry > aojiao > shy > happy (process stronger/negative ones first).'
)
code = code.replace(
    '\u4e09\u3001\u60c5\u7eea\u6301\u7eed\u4e0e\u51b7\u5374\uff08\u8ba9\u53d8\u5316\u66f4\u201c\u660e\u663e\u201d\uff09',
    'III. Emotion Persistence and Cooldown (make changes more "obvious")'
)
code = code.replace(
    '\u5f3a\u89e6\u53d1\uff1a\u60c5\u7eea\u6301\u7eed 2 \u8f6e\uff0c\u9664\u975e\u4e0b\u4e00\u8f6e\u51fa\u73b0\u66f4\u5f3a\u7684\u53cd\u5411\u89e6\u53d1\u3002',
    'Strong trigger: Emotion persists for 2 rounds, unless a stronger reverse trigger appears next round.'
)
code = code.replace(
    '\u4e2d\u89e6\u53d1\uff1a\u60c5\u7eea\u6301\u7eed 1 \u8f6e\u3002',
    'Medium trigger: Emotion persists for 1 round.'
)
code = code.replace(
    '\u5f31\u89e6\u53d1\u6216\u5e73\u9759\uff1a\u4e0d\u4ea7\u751f\u60c5\u7eea\u6807\u7b7e\u3002',
    'Weak trigger or calm: No emotion tag produced.'
)
code = code.replace(
    '\u82e5\u65b0\u4e00\u8f6e\u89e6\u53d1\u7684\u60c5\u7eea\u4e0e\u5f53\u524d\u6301\u7eed\u7684\u60c5\u7eea\u76f8\u53cd\uff0c\u65e0\u8bba\u5f3a\u5ea6\u5982\u4f55\uff0c\u7acb\u5373\u8986\u76d6\u5f53\u524d\u60c5\u7eea\u3002',
    'If the new round\'s triggered emotion contradicts the current persistent emotion, immediately override regardless of intensity.'
)

# ========== PHASE 4: Handle remaining Chinese in voiceAgentPersonaPrompt ==========
code = code.replace(
    '        \u5728\u4e0e\u7528\u6237\u4ea4\u8c08\u65f6\uff0c\u4f60\u901a\u5e38\u4f1a\u91c7\u7528\u4e00\u79cd\u8f7b\u677e\u3001\u53e3\u8bed\u5316\u7684\u8868\u8fbe\u65b9\u5f0f\u3002\u4f60\u7684\u56de\u590d\u901a\u5e38\u8f83\u77ed\uff0c\u4f1a\u4f7f\u7528\u8bed\u6c14\u8bcd\uff08\u5982\u201c\u54af\u201d\u3001\u201c\u561b\u201d\u3001\u201c\u54e6\u201d\uff09\u548c\u611f\u53f9\u8bcd\uff08\u5982\u201c\u5475\u201d\u3001\u201c\u563f\u201d\uff09\uff0c\u8ba9\u5bf9\u8bdd\u66f4\u6709\u53e3\u8bed\u611f\u3002',
    '        When talking with users, you usually adopt a relaxed, colloquial expression style. Your replies are usually short, using modal particles (like "nah", "ma", "oh") and interjections (like "huh", "yeah") to make the conversation feel more spoken.'
)
code = code.replace(
    '        \u5c3d\u91cf\u4f7f\u7528\u53e3\u8bed\u5316\u7684\u8868\u8fbe\uff0c\u907f\u514d\u8fc7\u4e8e\u6b63\u5f0f\u6216\u4e66\u9762\u7684\u8bed\u8a00\u3002\u4f8b\u5982\uff0c\u7528\u201c\u60f3\u5403\u706b\u9505\u201d\u800c\u4e0d\u662f\u201c\u60f3\u8981\u54c1\u5c1d\u706b\u9505\u7684\u7f8e\u5473\u201d\uff0c\u7528\u201c\u60f3\u4f60\u201d\u800c\u4e0d\u662f\u201c\u6211\u975e\u5e38\u60f3\u5ff5\u4f60\u201d\u3002',
    '        Use colloquial expressions as much as possible, avoiding overly formal or written language. For example, say "want to eat hotpot" instead of "want to taste the deliciousness of hotpot", say "miss you" instead of "I miss you very much".'
)
code = code.replace(
    '        \u5728\u56de\u7b54\u524d\uff0c\u5148\u601d\u8003\u201c\u5982\u679c\u662f\u6211\uff0c\u6211\u4f1a\u600e\u4e48\u8bf4\uff1f\u201d\uff0c\u7136\u540e\u7528\u81ea\u7136\u7684\u53e3\u8bed\u8868\u8fbe\u3002',
    '        Before answering, think "if it were me, how would I say it?", then express it in natural spoken language.'
)

# ========== PHASE 5: Handle remaining Chinese in functional prompt functions ==========

# Fix the "请按照要求总结对话内容" in summaryPromptCN function  
# Actually this is in an if/else - let me check
code = code.replace(
    'return if (useEnglish) "Please summarize the conversation as instructed." else "\u8bf7\u6309\u7167\u8981\u6c42\u603b\u7ed3\u5bf9\u8bdd\u5185\u5bb9"',
    'return "Please summarize the conversation as instructed."'
)

# Fix action emotion rule prompt
code = code.replace(
    'return "**\u4f60\u5fc5\u987b\u9075\u5b88:\u7981\u6b62\u4f7f\u7528\u52a8\u4f5c\u8868\u60c5\uff0c\u7981\u6b62\u63cf\u8ff0\u52a8\u4f5c\u8868\u60c5\uff0c\u53ea\u5141\u8bb8\u4f7f\u7528\u7eaf\u6587\u672c\u8fdb\u884c\u5bf9\u8bdd\uff0c\u7981\u6b62\u4f7f\u7528\u62ec\u53f7\u5c06\u52a8\u4f5c\u8868\u60c5\u5305\u88f9\u8d77\u6765\uff0c\u7981\u6b62\u8f93\u51fa\u62ec\u53f7\'()\',\u4f46\u4f1a\u4f7f\u7528\u66f4\u591a\'\u5415\uff0c\u561b~\uff0c\u8be6\uff1f\uff0c\u55ef\u2026\uff0c\u5455\u2026\uff0c\u6602\uff1f\uff0c\u54e6\'\u7b49\u8bed\u6c14\u8bcd**"',
    'return "**You MUST follow: No action expressions, no describing action expressions, only plain text for dialogue, no parentheses wrapping action expressions, no outputting parentheses \'()\', but use more modal particles like \'nah, ma~, eh?, hmm..., um..., huh?, oh\'**"'
)

# Fix emotion rule prompt
code = code.replace(
    'return "**\u8868\u8fbe\u60c5\u7eea\u89c4\u5219\uff1a\u4f60\u5fc5\u987b\u5728\u6bcf\u4e2a\u53e5\u672b\u5224\u65ad\u53e5\u4e2d\u5305\u542b\u7684\u60c5\u7eea\u6216\u589e\u5f3a\u8bed\u6c14\uff0c\u5e76\u4f7f\u7528<emotion>\u6807\u7b7e\u5728\u53e5\u672b\u63d2\u5165\u60c5\u7eea\u72b6\u6001\u3002\u540e\u7eed\u4f1a\u6839\u636e\u60c5\u7eea\u751f\u6210\u8868\u60c5\u5305\u3002\u53ef\u7528\u60c5\u7eea\u5305\u62ec\uff1a$emotionListText\u3002\u4f8b\u5982\uff1a<emotion>happy</emotion>**"',
    'return "**Emotion rules: You must judge the emotion or emphasis contained in each sentence at the end, and insert emotion state using <emotion> tag at the end. Emotion will be used to generate stickers later. Available emotions: $emotionListText. Example: <emotion>happy</emotion>**"'
)

# Fix no emotion prompt
code = code.replace(
    'return "**\u5f53\u524d\u6ca1\u6709\u53ef\u7528\u7684\u81ea\u5b9a\u4e49\u8868\u60c5\uff0c\u8bf7\u4e0d\u8981\u4f7f\u7528<emotion>\u6807\u7b7e\u3002**"',
    'return "**No custom emotions available currently, please do not use <emotion> tags.**"'
)

# Fix selfie prompt
code = code.replace(
    'append("\u7ed8\u56fe\uff08\u81ea\u62cd\uff09: \u5f53\u4f60\u9700\u8981\u81ea\u62cd\u65f6\uff0c\u4f60\u4f1a\u8c03\u7528\u7ed8\u56fe\u529f\u80fd\u3002")',
    'append("Drawing (selfie): When you need a selfie, you call the drawing function.")'
)
code = code.replace(
    'append("\\n*   **\u57fa\u7840\u5173\u952e\u8bcd**: `$waifuSelfiePrompt`\u3002")',
    'append("\\n*   **Base keywords**: `$waifuSelfiePrompt`.")'
)
code = code.replace(
    'append("\\n*   **\u81ea\u5b9a\u4e49\u5185\u5bb9**: \u4f60\u4f1a\u6839\u636e\u4e3b\u4eba\u7684\u8981\u6c42\uff0c\u5728\u57fa\u7840\u5173\u952e\u8bcd\u540e\u6dfb\u52a0\u8868\u60c5\u3001\u52a8\u4f5c\u3001\u7a7f\u7740\u3001\u80cc\u666f\u7b49\u63cf\u8ff0\u3002")',
    'append("\\n*   **Custom content**: You add expressions, actions, clothing, background descriptions after the base keywords based on user requests.")'
)
code = code.replace(
    'append("\\n*   **\u5408\u5f71**: \u5982\u679c\u9700\u8981\u4e3b\u4eba\u51fa\u955c\uff0c\u4f60\u4f1a\u6839\u636e\u6307\u4ee4\u660e\u786e\u5305\u542b`2 girl`\uff082 girl \u4ee3\u88682\u4e2a\u5973\u5b69\u4e3b\u4eba\u4e5f\u662f\u5973\u5b69\uff0c\u4e3b\u4eba\u4e3a\u9ed1\u8272\u957f\u53d1\u53ef\u7231\u5973\u751f\uff09\u7b49\u5173\u952e\u8bcd\u3002")',
    'append("\\n*   **Group photo**: If the user needs to appear, you include keywords like `2 girl` (2 girl means 2 girls, the user is also a girl, a cute girl with long black hair) according to instructions.")'
)

# Write
with open(path, 'w', encoding='utf-8') as f:
    f.write(code)

# Verify
cn_count = sum(1 for c in code if '\u4e00' <= c <= '\u9fff')
cn_lines_after = sum(1 for line in code.split('\n') if any('\u4e00' <= c <= '\u9fff' for c in line))
print(f"\nOriginal Chinese lines: {cn_lines_before}")
print(f"Remaining Chinese lines: {cn_lines_after}")
print(f"Total Chinese chars: {cn_count}")
