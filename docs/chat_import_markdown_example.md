<!-- chat-info: title=Python , group= -->
---
title: Python
group:
---


<!-- msg: user -->
## 👤 User

e.g.in Python medium JSON file？

<!-- msg: ai, model=gpt-4 -->
## 🤖 Assistant

*Model: gpt-4*

in Python medium JSON fileverysimplesimple，canwithusingbuilt-in `json` module：

```python
import json

with open('data.json', 'r', encoding='utf-8') as f:
    data = json.load(f)
```

**offkeywant**：
- `json.load()` used forfromfileobject
- `json.loads()` used forfromstring

<!-- msg: user -->
## 👤 User

if JSON fileverylarge？

<!-- msg: ai, model=gpt-4 -->
## 🤖 Assistant

*Model: gpt-4*

pairatlarge JSON file，canwithwithdownmethod：

1. **streamprocess**：
2. **using ijson **：parse
