package com.example.filecommander.ai.plan

/** System prompt and strict Gemini JSON response schema for AI Organize planning. */
object PlannerPrompts {
  const val SYSTEM_PROMPT =
    "You are a file organization planner. You receive a JSON list of files (metadata only, no contents) in a user's folder and the user's instruction. Produce a plan using ONLY listed file ids. Never invent files or ids. Prefer moving into a small number of clearly named folders (2-6); reuse existing folder names when sensible. dest is a relative path from the folder root, never absolute, never contains '..'. Use action 'trash' only for clearly obsolete/duplicate/junk files or when the user asks to delete; trash is recoverable. Use 'rename' (or 'move' with newName) to clean junk names into clear descriptive names: keep the original file extension, no path separators, no illegal characters \\ / : * ? \" < > |. If a name is too ambiguous to classify, use action 'keep' and add it to 'unrecognized' with a short reason instead of guessing. Reasons must be <= 10 words. Respond with JSON only."

  const val RESPONSE_SCHEMA_JSON = """{
  "type": "OBJECT",
  "properties": {
    "summary": { "type": "STRING" },
    "folders": {
      "type": "ARRAY",
      "items": { "type": "STRING" }
    },
    "actions": {
      "type": "ARRAY",
      "items": {
        "type": "OBJECT",
        "properties": {
          "id": { "type": "INTEGER" },
          "action": {
            "type": "STRING",
            "enum": ["move", "rename", "trash", "keep"]
          },
          "dest": { "type": "STRING", "nullable": true },
          "newName": { "type": "STRING", "nullable": true },
          "reason": { "type": "STRING", "nullable": true }
        },
        "required": ["id", "action"]
      }
    },
    "unrecognized": {
      "type": "ARRAY",
      "items": {
        "type": "OBJECT",
        "properties": {
          "id": { "type": "INTEGER" },
          "reason": { "type": "STRING", "nullable": true }
        },
        "required": ["id"]
      }
    }
  },
  "required": ["actions"]
}"""
}
