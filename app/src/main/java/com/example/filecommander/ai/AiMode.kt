package com.example.filecommander.ai

/** Active interaction mode on the AI Organize tab. */
enum class AiMode {
  PLAN,
  CHAT,
}

/** Speaker role for a single turn inside read-only folder chat history. */
enum class ChatRole {
  USER,
  MODEL,
}

/** Single message turn sent to Gemini during Chat mode conversations. */
data class ChatTurn(
  val role: ChatRole,
  val text: String,
)
