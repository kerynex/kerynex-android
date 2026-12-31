package io.github.kerynex.android.base

object Routes {
  const val INTRO = "intro"
  const val LOGIN = "login"
  const val MAIN = "main"
  const val CHAT = "chat/{conversationId}?messageId={messageId}"
  const val CHAT_SEARCH = "chat_search"
  const val FRIEND_REQUESTS = "friend_requests"
  const val GROUP_CHATS = "group_chats"
  const val GROUP_DETAIL = "group_detail/{groupId}"
  const val AGENT_ADMIN = "agent_admin"
  const val AGENT_SEARCH = "agent_search"
  const val CREATE_GROUP = "create_group"
  const val SEARCH = "search?tab={tab}"
  const val SEARCH_TAB_MESSAGES = "messages"
  const val SEARCH_TAB_USERS = "users"
  const val SETTINGS = "settings"
  const val USER_PROFILE = "user_profile"
  const val EDIT_PROFILE = "edit_profile"
  const val DEVICES = "devices"
  const val ACCOUNT_SECURITY = "settings/account"
  const val NOTIFICATION_SETTINGS = "settings/notifications"
  const val BLOCKED_USERS = "settings/blocked"
  const val LANGUAGE_SETTINGS = "settings/language"
  const val CACHE = "settings/cache"
  const val ABOUT = "settings/about"

  fun chatRoute(conversationId: String, messageId: Long = 0, threadRoot: Long? = null) =
    "chat/$conversationId?messageId=$messageId" + (threadRoot?.let { "&threadRoot=$it" } ?: "")
  fun chatSearchRoute(conversationId: String) = "$CHAT_SEARCH/$conversationId"
  fun agentRoute(id: Int) = "$AGENT_ADMIN/$id"
  fun userProfileRoute(userId: Int) = "$USER_PROFILE/$userId"
  fun groupDetailRoute(groupId: Int) = "group_detail/$groupId"
  fun searchRoute(tab: String = SEARCH_TAB_MESSAGES) = "search?tab=$tab"
}
