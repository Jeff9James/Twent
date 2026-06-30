import re

path = r'C:\Users\HP\Downloads\twent\app\src\main\java\com\ai\assistance\operit\core\config\FunctionalPrompts.kt'

with open(path, 'r', encoding='utf-8') as f:
    code = f.read()

# 1. Replace Chinese SUMMARY_PROMPT with alias to SUMMARY_PROMPT_EN
# Match: const val SUMMARY_PROMPT = """ (then Chinese content until closing """)
# Use [\s\S] instead of . for DOTALL with \r\n
pattern = r'    const val SUMMARY_PROMPT = """[\s\S]*?"""\r?\n'
match = re.search(pattern, code)
if match:
    text = match.group()
    has_chinese = any('\u4e00' <= c <= '\u9fff' for c in text)
    print(f"SUMMARY_PROMPT block found, has_chinese={has_chinese}, length={len(text)}")
    if has_chinese:
        code = code[:match.start()] + '    const val SUMMARY_PROMPT = SUMMARY_PROMPT_EN\r\n' + code[match.end():]
        print("  -> Replaced with alias")
else:
    print("SUMMARY_PROMPT block NOT found")

# 2. Fix summaryPrompt function
old = '        return if (useEnglish) SUMMARY_PROMPT_EN else SUMMARY_PROMPT\r\n'
new = '        return SUMMARY_PROMPT_EN\r\n'
if old in code:
    code = code.replace(old, new)
    print("Fixed summaryPrompt")
else:
    print("summaryPrompt pattern not found (may already be fixed)")

# 3. Remove Chinese branch in buildSummarySystemPrompt
pattern2 = r'                \} else \{\r?\n                    """\r?\n                    [\s\S]*?""".trimIndent\(\)\r?\n                \}'
match2 = re.search(pattern2, code)
if match2:
    text = match2.group()
    has_cn = any('\u4e00' <= c <= '\u9fff' for c in text)
    print(f"buildSummarySystemPrompt Chinese branch found, has_cn={has_cn}")
    if has_cn:
        code = code[:match2.start()] + code[match2.end():]
        print("  -> Removed")
else:
    print("buildSummarySystemPrompt Chinese branch NOT found")

# 4. Remove FILE_BINDING_MERGE_PROMPT_CN
pattern3 = r'    const val FILE_BINDING_MERGE_PROMPT_CN = """[\s\S]*?"""\r?\n'
match3 = re.search(pattern3, code)
if match3:
    text = match3.group()
    has_cn = any('\u4e00' <= c <= '\u9fff' for c in text)
    print(f"FILE_BINDING_MERGE_PROMPT_CN found, has_cn={has_cn}")
    if has_cn:
        code = code[:match3.start()] + code[match3.end():]
        print("  -> Removed")
else:
    print("FILE_BINDING_MERGE_PROMPT_CN NOT found")

# 5. Fix fileBindingMergePrompt
old5 = '        return if (useEnglish) FILE_BINDING_MERGE_PROMPT else FILE_BINDING_MERGE_PROMPT_CN\r\n'
new5 = '        return FILE_BINDING_MERGE_PROMPT\r\n'
if old5 in code:
    code = code.replace(old5, new5)
    print("Fixed fileBindingMergePrompt")
else:
    print("fileBindingMergePrompt already fixed")

# 6. Fix memoryAutoCategorizeUserMessage
old6 = '        return if (useEnglish) "Please categorize the memories above." else "\u8bf7\u4e3a\u4ee5\u4e0a\u8bb0\u5fc6\u5206\u7c7b"\r\n'
new6 = '        return "Please categorize the memories above."\r\n'
if old6 in code:
    code = code.replace(old6, new6)
    print("Fixed memoryAutoCategorizeUserMessage")
else:
    print("memoryAutoCategorizeUserMessage already fixed")

# 7. Fix knowledgeGraphExistingMemoriesPrefix - remove else branch
old7 = '''        return if (useEnglish) {
            "To avoid duplicates, please refer to these potentially relevant existing memories. If an extracted entity is semantically the same as an existing memory, use the `alias_for` field:\\n"
        } else {
            "\u4e3a\u907f\u514d\u91cd\u590d\uff0c\u8bf7\u53c2\u8003\u4ee5\u4e0b\u8bb0\u5fc6\u5e93\u4e2d\u53ef\u80fd\u76f8\u5173\u7684\u5df2\u6709\u8bb0\u5fc6\u3002\u5728\u63d0\u53d6\u5b9e\u4f53\u65f6\uff0c\u5982\u679c\u53d1\u73b0\u4e0e\u4e0b\u5217\u8bb0\u5fc6\u8bed\u4e49\u76f8\u540c\u7684\u5b9e\u4f53\uff0c\u8bf7\u4f7f\u7528`alias_for`\u5b57\u6bb5\u8fdb\u884c\u6807\u6ce8：\\n"
        }'''
new7 = '        return "To avoid duplicates, please refer to these potentially relevant existing memories. If an extracted entity is semantically the same as an existing memory, use the `alias_for` field:\\n"'
if old7 in code:
    code = code.replace(old7, new7)
    print("Fixed knowledgeGraphExistingMemoriesPrefix")
else:
    print("knowledgeGraphExistingMemoriesPrefix pattern not found")

# 8. Fix knowledgeGraphNoExistingMemoriesMessage
old8 = '''        return if (useEnglish) {
            "The memory library is empty or no relevant memories were found. You may extract entities freely."
        } else {
            "\u8bb0\u5fc6\u5e93\u76ee\u524d\u4e3a\u7a7a\u6216\u6ca1\u6709\u627e\u5230\u76f8\u5173\u8bb0\u5fc6\uff0c\u8bf7\u81ea\u7531\u63d0\u53d6\u5b9e\u4f53\u3002"
        }'''
new8 = '        return "The memory library is empty or no relevant memories were found. You may extract entities freely."'
if old8 in code:
    code = code.replace(old8, new8)
    print("Fixed knowledgeGraphNoExistingMemoriesMessage")
else:
    print("knowledgeGraphNoExistingMemoriesMessage pattern not found")

# 9. Fix knowledgeGraphExistingFoldersPrompt
old9 = '''            return if (useEnglish) {
                "No folder categories exist yet. Please create a suitable category based on the content."
            } else {
                "\u5f53\u524d\u8fd8\u6ca1\u6709\u6587\u4ef6\u5939\u5206\u7c7b\uff0c\u8bf7\u6839\u636e\u5185\u5bb9\u521b\u5efa\u4e00\u4e2a\u5408\u9002\u7684\u5206\u7c7b\u3002"
            }'''
new9 = '            return "No folder categories exist yet. Please create a suitable category based on the content."'
if old9 in code:
    code = code.replace(old9, new9)
    print("Fixed knowledgeGraphExistingFoldersPrompt")
else:
    print("knowledgeGraphExistingFoldersPrompt pattern not found")

# 10. Fix existing folders line
old10 = '"\u5f53\u524d\u5df2\u5b58\u5728\u7684\u6587\u4ef6\u5939\u5206\u7c7b\u4ee5\u4e0b\uff0c\u8bf7\u4f18\u5148\u4f7f\u7528\u6216\u53c2\u8003\u5b83\u4eec\u6765\u51b3\u5b9a\u65b0\u77e5\u8bc6\u7684\u5206\u7c7b\uff1a\\n$joined"'
new10 = '"Existing folder categories are listed below. Please use or reference them when deciding the classification for new knowledge:\\n$joined"'
if old10 in code:
    code = code.replace(old10, new10)
    print("Fixed existing folders line")
else:
    print("existing folders line not found")

# 11. Fix deduplication message
old11 = '        return if (useEnglish) "[IMPORTANT: deduplicate memories]\\n" else "\u3010\u91cd\u8981\u6307\u4ee4\uff1a\u6e05\u7406\u91cd\u590d\u8bb0\u5fc6\u3011\\n"'
new11 = '        return "[IMPORTANT: deduplicate memories]\\n"'
if old11 in code:
    code = code.replace(old11, new11)
    print("Fixed deduplication message")
else:
    print("deduplication message not found")

# 12. Fix SUMMARY_MARKER_CN
old12 = '    const val SUMMARY_MARKER_CN = "==========\u5bf9\u8bdd\u6458\u8981=========="'
new12 = '    const val SUMMARY_MARKER_CN = "==========Conversation Summary=========="'
if old12 in code:
    code = code.replace(old12, new12)
    print("Fixed SUMMARY_MARKER_CN")
else:
    print("SUMMARY_MARKER_CN not found")

# 13. Fix duplicate memories message
old13 = '"\u53d1\u73b0 $count \u4e2a\u6807\u9898\u5b8c\u5168\u76f8\u540c\u7684\u8bb0\u5fc6: \\"$title\\"。\u8bf7\u5728\u672c\u6b21\u5206\u6790\u4e2d\u4f7f\u7528 `merge` \u529f\u80fd\u5c06\u5b83\u4eec\u5408\u5e76\u6210\u4e00\u4e2a\u5355\u4e00\u3001\u66f4\u5b8c\u5584\u7684\u8bb0\u5fc6\u3002"'
new13 = '"Found $count memories with the exact same title: \\"$title\\". Please use the `merge` function in this analysis to combine them into a single, more complete memory."'
if old13 in code:
    code = code.replace(old13, new13)
    print("Fixed duplicate memories message")
else:
    print("duplicate memories message not found")

# Write
with open(path, 'w', encoding='utf-8') as f:
    f.write(code)

# Verify
cn_count = sum(1 for c in code if '\u4e00' <= c <= '\u9fff')
print(f"\nChinese chars remaining: {cn_count}")
operit_count = code.count('Operit') - code.count('OperitMiniApp') - code.count('package com.ai.assistance.operit') - code.count('import com.ai.assistance.operit')
print(f"Operit references (excluding code/API): {operit_count}")
