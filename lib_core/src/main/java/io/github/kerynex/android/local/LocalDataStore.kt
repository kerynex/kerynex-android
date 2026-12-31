package io.github.kerynex.android.local

import io.github.kerynex.android.core.toReactionData
import android.content.ContentValues
import io.github.kerynex.android.core.TextEntityData
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import io.github.kerynex.android.core.AgentCommandData
import io.github.kerynex.android.core.AgentInfoData
import io.github.kerynex.android.core.ConversationData
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.ContactRelationship
import io.github.kerynex.android.core.MessageContent
import io.github.kerynex.android.core.MessageData
import io.github.kerynex.android.core.MessageTimelineData
import io.github.kerynex.android.core.MessageReplyContextData
import io.github.kerynex.android.core.MessageStreamPhase
import io.github.kerynex.android.core.MessageSearchResultData
import io.github.kerynex.android.core.GroupData
import io.github.kerynex.android.core.GroupMemberData
import io.github.kerynex.android.core.LocalMessageData
import io.github.kerynex.android.core.MediaFileData
import io.github.kerynex.android.core.PendingRequestData
import io.github.kerynex.android.core.PendingFriendRequest
import io.github.kerynex.android.core.ProfileData
import io.github.kerynex.android.core.MessageSendState
import io.github.kerynex.android.core.previewText
import io.github.kerynex.android.core.mergeStreamContent
import com.shared.v1.ConversationActionType
import io.github.kerynex.android.core.ConversationType
import io.github.kerynex.android.core.MemberRole
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalDataStore @Inject constructor(
  @ApplicationContext context: Context
) {
  private val database = NativeDatabase(context)
  private val readableDatabase get() = database
  private val writableDatabase get() = database

  fun close() = database.close()

  internal fun checkpoint(session: String): Int? =
    database.rawQuery("SELECT sn FROM sync_checkpoint WHERE session=?", arrayOf(session))
      .use {
        if (it.moveToFirst()) it.getInt(0) else null
      }

  internal fun clearCheckpoint() {
    database.delete("sync_checkpoint", null, null)
  }

  internal fun setCheckpoint(session: String, sn: Int) {
    database.transaction {
      clearCheckpoint()
      execSQL("INSERT INTO sync_checkpoint(session,sn) VALUES(?,?)", arrayOf<Any>(session, sn))
    }
  }

  private fun <T> Cursor.collectRows(convert: Cursor.() -> T) = use { cursor ->
    buildList {
      while (cursor.moveToNext()) {
        add(cursor.convert())
      }
    }
  }

  fun observeConversations(limit: Int = 50, beforeTime: Long? = null): Flow<List<ConversationData>> =
    database.observe {
      val pending = database.projection("previews")
        .collectRows { toLocalMessageData() }
        .distinctBy { it.conversationId }
        .associateBy { it.conversationId }
      database.projection("threads")
        .collectRows {
          val row = toConversationData()
          row.copy(localPreview = pending[row.conversationId], draft = stringOrNull("draft_text"))
        }
        .filter { null == beforeTime || it.activityTime < beforeTime }
        .sortedWith(compareByDescending<ConversationData> { it.activityTime }
          .thenByDescending { it.lastMessageId }
          .thenBy { it.conversationId })
        .take(limit.coerceAtLeast(1))
    }

  private fun readTimeline(id: String, oldest: Long, limit: Int) =
    database.projection("timeline", id, oldest, limit)
      .collectRows { toMessageData() }

  private fun timeline(id: String, oldest: Long, limit: Int) = database.observe { readTimeline(id, oldest, limit) }

  // Read both sides under one database lock so an acknowledgement cannot leave a gap between emissions.
  fun observeChatTimeline(id: String, oldest: Long?) = database.observe {
    val remote = readTimeline(id, oldest ?: 0L, if (null == oldest) 50 else -1)
    MessageTimelineData(remote, listLocalMessages(id.toLong()))
  }

  fun observeThread(id: String, root: Long, oldest: Long?) = database.observe {
    val remote = database.projection("discussion", id, root, oldest ?: 0L, if (oldest == null) 50 else -1)
      .collectRows { toMessageData() }
    val targets = remote.mapTo(mutableSetOf(root)) { it.messageId }
    MessageTimelineData(remote, listLocalMessages(id.toLong()).filter { it.replyToMessageId in targets })
  }

  fun observeMessageWindow(conversationId: String, oldestId: Long) = timeline(conversationId, oldestId, -1)

  fun getReactionState(conversationId: String, messageId: Long): io.github.kerynex.android.core.ReactionState? =
    readableDatabase.rawQuery("SELECT payload, own_revision FROM reaction_snapshots WHERE conversation_id = ? AND message_id = ?", arrayOf(conversationId, "$messageId"))
      .use {
        if (it.moveToFirst()) io.github.kerynex.android.core.ReactionState(com.shared.v1.MessageReactionView.parseFrom(it.getBlob(0)), it.getLong(1)) else null
      }

  fun upsertReactions(view: com.shared.v1.MessageReactionView) {
    writableDatabase.transaction {
      val old = getReactionState("${view.state.conversationId}", view.state.messageId)
        ?: io.github.kerynex.android.core.ReactionState(com.shared.v1.MessageReactionView.getDefaultInstance())
      saveReactionState(old.merge(view), this)
    }
  }

  fun applyReactionEvent(event: com.shared.v1.MessageReactionsChangedEvent, userId: Int) {
    writableDatabase.transaction {
      val old = getReactionState("${event.state.conversationId}", event.state.messageId)
        ?: io.github.kerynex.android.core.ReactionState(com.shared.v1.MessageReactionView.newBuilder()
          .setState(event.state.toBuilder()
            .setRevision(0)
            .clearCounts())
          .build())
      saveReactionState(old.apply(event, userId), this)
    }
  }

  private fun saveReactionState(state: io.github.kerynex.android.core.ReactionState, db: NativeDatabase) {
    db.insertWithOnConflict("reaction_snapshots", null, ContentValues()
      .apply {
        this.put("conversation_id", "${state.view.state.conversationId}")
        this.put("message_id", state.view.state.messageId)
        this.put("own_revision", state.ownRevision)
        this.put("payload", state.view.toByteArray())
      }, SQLiteDatabase.CONFLICT_REPLACE)
  }

  fun saveDraft(conversationId: String, text: String, entities: List<TextEntityData>) {
    writableDatabase.transaction {
      if (text.isBlank()) delete("drafts", "conversation_id = ?", arrayOf(conversationId))
      else {
        ensureConversation(conversationId, this)
        insertWithOnConflict("drafts", null, ContentValues()
          .apply {
            this.put("conversation_id", conversationId)
            this.put("text", text)
            this.put("text_entities", io.github.kerynex.android.core.validTextEntities(text, entities)
              .encodeTextEntities())
          }, SQLiteDatabase.CONFLICT_REPLACE)
      }
    }
  }

  fun getDraft(conversationId: String): Pair<String, List<TextEntityData>> =
    readableDatabase.rawQuery("SELECT text, text_entities FROM drafts WHERE conversation_id = ?", arrayOf(conversationId))
      .use {
        if (it.moveToFirst()) it.getString(0) to it.getString(1)
          .decodeTextEntities() else "" to emptyList()
      }

  fun clearDrafts() { writableDatabase.transaction { delete("drafts", null, null) } }

  fun conversationVersions(): Map<String, Long> = readableDatabase.rawQuery(
    "SELECT conversation_id, updated_at FROM conversations", emptyArray()
  )
    .use { cursor -> buildMap { while (cursor.moveToNext()) put(cursor.getString(0), cursor.getLong(1)) } }

  fun observeMessages(conversationId: String, limit: Int = 50) = timeline(conversationId, 0, limit.coerceAtLeast(1))

  fun observeLocalMessages(conversationId: String) = database.observe { listLocalMessages(conversationId.toLong()) }
  fun observeContacts() = database.observe(::listContacts)

  internal fun observeContactIds() = database.observe {
    readableDatabase.rawQuery("SELECT user_id FROM contacts", emptyArray())
      .use { cursor ->
        buildSet {
          while (cursor.moveToNext()) {
            add(cursor.getInt(0))
          }
        }
      }
  }

  internal fun observeRelationship(userId: Int, conversationId: Long) = database.observe {
    // Membership cannot be inferred from a cached public profile or from a nullable alias.
    val sql = """
      SELECT EXISTS(SELECT 1 FROM contacts WHERE user_id = ?1) AS is_contact,
             (SELECT alias FROM contacts WHERE user_id = ?1) AS alias,
             EXISTS(SELECT 1 FROM blocked_users WHERE user_id = ?1) AS blocked,
             (SELECT is_muted FROM conversations WHERE conversation_id = ?2) AS muted
    """.trimIndent()
    readableDatabase.rawQuery(sql, arrayOf(userId.toString(), conversationId.toString()))
      .use { row ->
        check(row.moveToFirst())
        ContactRelationship(
          isContact = 0 != row.getInt(0),
          alias = row.getString(1),
          blocked = 0 != row.getInt(2),
          muted = if (row.isNull(3)) null else 0 != row.getInt(3)
        )
      }
  }
  fun observeGroups() = database.observe(::listGroups)
  fun observePendingRequests() = database.observe { listPendingRequests(limit = Int.MAX_VALUE) }

  fun upsertConversations(conversations: List<ConversationData>, expectedVersions: Map<String, Long>? = null) {
    if (conversations.isEmpty()) return
    writableDatabase.transaction {
      conversations.forEach { upsertConversation(it, this, expectedVersions) }
    }
  }

  fun upsertConversation(conversation: ConversationData) {
    writableDatabase.transaction {
      upsertConversation(conversation, this)
    }
  }

  fun listConversations(limit: Int = 50, beforeTime: Long? = null): List<ConversationData> {
    val clauses = mutableListOf("deleted = 0")
    val args = mutableListOf<String>()
    if (beforeTime != null) {
      clauses += "last_message_time < ?"
      args += beforeTime.toString()
    }

    val sql = """
            SELECT * FROM conversation_profiles
            WHERE ${clauses.joinToString(" AND ")}
            ORDER BY last_message_time DESC, last_message_id DESC
            LIMIT ?
        """.trimIndent()
    args += limit.coerceAtLeast(1)
      .toString()

    return readableDatabase.rawQuery(sql, args.toTypedArray())
      .use { cursor ->
        buildList {
          while (cursor.moveToNext()) {
            add(cursor.toConversationData())
          }
        }
      }
  }

  fun searchConversations(query: String): List<ConversationData> {
    val name = query.trim()
    if (name.isEmpty()) {
      return emptyList()
    }
    return readableDatabase.rawQuery(
      """
        SELECT * FROM conversation_profiles
        WHERE deleted = 0 AND (0 < instr(lower(title), lower(?1)) OR 0 < instr(lower(display_name), lower(?1)))
        ORDER BY last_message_time DESC, last_message_id DESC
        LIMIT 30
      """.trimIndent(), arrayOf(name)
    ).use { cursor ->
      buildList {
        while (cursor.moveToNext()) {
          add(cursor.toConversationData())
        }
      }
    }
  }

  fun getConversation(conversationId: Long): ConversationData? {
    return readableDatabase.rawQuery(
      "SELECT * FROM conversation_profiles WHERE conversation_id = ? AND deleted = 0",
      arrayOf(conversationId.toString())
    )
      .use { cursor ->
        if (cursor.moveToFirst()) cursor.toConversationData() else null
      }
  }

  fun upsertContacts(contacts: List<ContactData>) {
    if (contacts.isEmpty()) return
    writableDatabase.transaction {
      contacts.forEach { contact ->
        insertWithOnConflict(
          "contacts",
          null,
          contact.toContentValues(),
          SQLiteDatabase.CONFLICT_REPLACE
        )
        insertWithOnConflict(
          "users_cache",
          null,
          contact.toUserCacheContentValues(),
          SQLiteDatabase.CONFLICT_REPLACE
        )
      }
    }
  }

  fun listContacts(): List<ContactData> {
    return readableDatabase.rawQuery(
      "SELECT * FROM contacts ORDER BY COALESCE(NULLIF(alias, ''), nickname, username) COLLATE NOCASE",
      emptyArray()
    )
      .use { cursor ->
        buildList {
          while (cursor.moveToNext()) {
            add(cursor.toContactData())
          }
        }
      }
  }

  fun deleteContact(userId: Int) {
    writableDatabase.delete("contacts", "user_id = ?", arrayOf(userId.toString()))
  }

  fun updateContactAlias(userId: Int, alias: String?) {
    val values = ContentValues()
      .apply {
        this.putNullable("alias", alias)
        this.put("updated_at", nextChangeVersion())
      }
    writableDatabase.update("contacts", values, "user_id = ?", arrayOf(userId.toString()))
  }

  fun clearContacts() {
    writableDatabase.delete("contacts", null, null)
  }

  fun upsertMyProfile(profile: ProfileData) {
    writableDatabase.transaction {
      delete("my_profile", "user_id != ?", arrayOf(profile.userId.toString()))
      insertWithOnConflict(
        "my_profile",
        null,
        profile.toContentValues(),
        SQLiteDatabase.CONFLICT_REPLACE
      )
      insertWithOnConflict(
        "users_cache",
        null,
        profile.toUserCacheContentValues(),
        SQLiteDatabase.CONFLICT_REPLACE
      )
    }
  }

  fun getMyProfile(): ProfileData? {
    return readableDatabase.rawQuery(
      "SELECT * FROM my_profile LIMIT 1",
      emptyArray()
    )
      .use { cursor ->
        if (cursor.moveToFirst()) cursor.toProfileData() else null
      }
  }

  // Publish a message and its accompanying identities together, including for a new thread.
  internal fun applyGatewayData(
    owner: Int,
    users: List<ContactData>,
    groups: List<GroupData>,
    message: MessageData?
  ) {
    if (0 >= owner || (users.isEmpty() && groups.isEmpty() && null == message)) {
      return
    }
    writableDatabase.transaction {
      if (null != message) {
        upsertMessage(message, this)
      }
      users.forEach { user ->
        if (0 >= user.userId) {
          return@forEach
        }
        insertWithOnConflict("users_cache", null, user.toUserCacheContentValues(), SQLiteDatabase.CONFLICT_REPLACE)
        // A pushed public profile cannot grant friendship or change a viewer's private alias.
        val profile = user.toContentValues()
          .apply { this.remove("alias") }
        update("contacts", profile, "user_id=?", arrayOf(user.userId.toString()))
        if (user.userId != owner) {
          val id = (maxOf(owner, user.userId)
            .toLong() shl 32) or minOf(owner, user.userId)
            .toLong()
          val title = user.nickname.ifBlank { user.username }
          updateThreadIdentity(id, ConversationType.CONVERSATION_TYPE_PRIVATE, user.userId, title, user.avatarURL)
        }
      }
      groups.forEach { group ->
        if (0 < group.groupId && com.shared.v1.GroupStatus.GROUP_STATUS_NORMAL_VALUE == group.status) {
          insertWithOnConflict("groups", null, group.toContentValues(), SQLiteDatabase.CONFLICT_REPLACE)
          updateThreadIdentity(group.groupId.toLong(), ConversationType.CONVERSATION_TYPE_GROUP, group.groupId, group.name, group.avatarURL)
        }
      }
    }
  }

  private fun NativeDatabase.updateThreadIdentity(id: Long, type: ConversationType, peer: Int, title: String, avatarURL: String) {
    if (title.isBlank()) {
      return
    }
    val values = ContentValues()
      .apply {
        this.put("conversation_type", type.number)
        this.put("peer_id", peer)
        this.put("display_name", title)
        this.put("avatar_url", avatarURL)
      }
    update("conversations", values, "conversation_id=?", arrayOf(id.toString()))
  }

  fun upsertUsers(users: List<ContactData>) {
    if (users.isEmpty()) return
    writableDatabase.transaction {
      users.forEach { user ->
        insertWithOnConflict(
          "users_cache",
          null,
          user.toUserCacheContentValues(),
          SQLiteDatabase.CONFLICT_REPLACE
        )
      }
    }
  }

  fun upsertUser(user: ContactData) {
    writableDatabase.insertWithOnConflict(
      "users_cache",
      null,
      user.toUserCacheContentValues(),
      SQLiteDatabase.CONFLICT_REPLACE
    )
  }

  fun getUser(userId: Int): ContactData? {
    return readableDatabase.rawQuery(
      "SELECT * FROM users_cache WHERE user_id = ?",
      arrayOf(userId.toString())
    )
      .use { cursor ->
        if (cursor.moveToFirst()) cursor.toUserCacheContactData() else null
      }
  }

  fun getPublicProfile(userId: Int): ContactData? {
    // Only the local contact record owns the viewer's alias.
    val contact = readableDatabase.rawQuery(
      "SELECT * FROM contacts WHERE user_id = ?",
      arrayOf(userId.toString())
    )
      .use { cursor ->
        if (cursor.moveToFirst()) cursor.toContactData() else null
      }
    return getUser(userId)
      ?.copy(alias = contact?.alias) ?: contact
  }

  fun getUserByUsername(username: String): ContactData? {
    return readableDatabase.rawQuery(
      "SELECT * FROM users_cache WHERE username = ? COLLATE NOCASE LIMIT 1",
      arrayOf(username)
    )
      .use { cursor ->
        if (cursor.moveToFirst()) cursor.toUserCacheContactData() else null
      }
  }

  fun getUsers(userIds: List<Int>): List<ContactData> {
    if (userIds.isEmpty()) return emptyList()
    return userIds.mapNotNull { getUser(it) }
  }

  fun deleteUserCache(userId: Int) {
    writableDatabase.delete("users_cache", "user_id = ?", arrayOf(userId.toString()))
  }

  fun clearUsersCache() {
    writableDatabase.delete("users_cache", null, null)
  }

  fun upsertAgents(
    agents: List<AgentInfoData>,
    featured: Boolean? = null,
    mine: Boolean? = null
  ) {
    if (agents.isEmpty()) return
    writableDatabase.transaction {
      agents.forEach { agent ->
        upsertAgent(agent, featured = featured, mine = mine, db = this)
      }
    }
  }

  fun upsertAgent(
    agent: AgentInfoData,
    featured: Boolean? = null,
    mine: Boolean? = null
  ) {
    writableDatabase.transaction {
      upsertAgent(agent, featured = featured, mine = mine, db = this)
    }
  }

  fun getAgent(agentUserId: Int): AgentInfoData? {
    return readableDatabase.rawQuery(
      "SELECT * FROM agents_cache WHERE user_id = ?",
      arrayOf(agentUserId.toString())
    )
      .use { cursor ->
        if (cursor.moveToFirst()) cursor.toAgentInfoData() else null
      }
  }

  fun listFeaturedAgents(limit: Int = 50): List<AgentInfoData> =
    listAgentsByFlag("is_featured", limit)

  fun listMyAgents(): List<AgentInfoData> =
    listAgentsByFlag("is_mine", Int.MAX_VALUE)

  fun updateAgentStatus(agentUserId: Int, status: Int) {
    val values = ContentValues()
      .apply {
        this.put("user_id", agentUserId)
        this.put("status", status)
        this.put("updated_at", nextChangeVersion())
      }
    val updated = writableDatabase.update("agents_cache", values, "user_id = ?", arrayOf(agentUserId.toString()))
    if (updated == 0) {
      writableDatabase.insertWithOnConflict(
        "agents_cache",
        null,
        ContentValues()
          .apply {
            this.put("user_id", agentUserId)
            this.put("username", "")
            this.put("nickname", "")
            this.put("avatar_url", "")
            this.put("signature", "")
            this.put("is_system_agent", 0)
            this.put("mini_app_enabled", 0)
            this.put("mini_app_url", "")
            this.put("mini_app_permissions", 0)
            this.put("commands", "[]")
            this.put("created_at", 0L)
            this.put("status", status)
            this.put("is_featured", 0)
            this.put("is_mine", 0)
            this.put("updated_at", nextChangeVersion())
          },
        SQLiteDatabase.CONFLICT_REPLACE
      )
    }
  }

  fun deleteAgent(agentUserId: Int) {
    writableDatabase.delete("agents_cache", "user_id = ?", arrayOf(agentUserId.toString()))
  }

  private fun listAgentsByFlag(flagColumn: String, limit: Int): List<AgentInfoData> {
    val sql = """
            SELECT * FROM agents_cache
            WHERE $flagColumn = 1
            ORDER BY nickname COLLATE NOCASE, username COLLATE NOCASE, user_id
            LIMIT ?
        """.trimIndent()
    return readableDatabase.rawQuery(sql, arrayOf(limit.coerceAtLeast(1)
      .toString()))
      .use { cursor ->
        buildList {
          while (cursor.moveToNext()) {
            add(cursor.toAgentInfoData())
          }
        }
      }
  }

  private fun upsertAgent(
    agent: AgentInfoData,
    featured: Boolean?,
    mine: Boolean?,
    db: NativeDatabase
  ) {
    val existing = db.rawQuery(
      "SELECT is_featured, is_mine FROM agents_cache WHERE user_id = ?",
      arrayOf(agent.userId.toString())
    )
      .use { cursor ->
        if (cursor.moveToFirst()) {
          (cursor.getInt(0) == 1) to (cursor.getInt(1) == 1)
        } else {
          false to false
        }
      }
    db.insertWithOnConflict(
      "agents_cache",
      null,
      agent.toContentValues(
        featured = featured ?: existing.first,
        mine = mine ?: existing.second
      ),
      SQLiteDatabase.CONFLICT_REPLACE
    )
  }

  internal fun observePendingCount() = database.observe {
    readableDatabase.rawQuery("SELECT COUNT(*) FROM pending_requests", emptyArray())
      .use { row ->
        check(row.moveToFirst())
        row.getInt(0)
      }
  }

  internal fun observePendingInbox() = database.observe {
    val sql = """
      SELECT r.*, u.user_id, u.username, u.nickname, u.avatar_url, u.signature
      FROM pending_requests AS r LEFT JOIN users_cache AS u ON u.user_id = r.from_user_id
      ORDER BY r.created_at DESC, r.request_id DESC
    """.trimIndent()
    readableDatabase.rawQuery(sql, emptyArray())
      .use { cursor ->
        val senderId = cursor.getColumnIndexOrThrow("user_id")
        buildList {
          while (cursor.moveToNext()) {
            val sender = if (cursor.isNull(senderId)) null else cursor.toUserCacheContactData()
            add(PendingFriendRequest(cursor.toPendingRequestData(), sender))
          }
        }
      }
  }

  internal fun mergePendingRequests(
    before: List<PendingRequestData>,
    fresh: List<PendingRequestData>,
    limit: Int,
    beforeTime: Long? = null,
    hasMore: Boolean = limit <= fresh.size,
    users: List<ContactData> = emptyList()
  ): Boolean {
    var applied = false
    writableDatabase.transaction {
      // A live event or a local decision during the fetch takes precedence over the snapshot.
      val current = listPendingRequests(beforeTime, limit)
      if (before != current) {
        applied = current == fresh
        return@transaction
      }
      // An older page must never delete requests from newer pages or invalidate an earlier decision.
      val clauses = mutableListOf<String>()
      val args = mutableListOf<String>()
      if (null != beforeTime) {
        clauses += "created_at < ?"
        args += beforeTime.toString()
      }
      if (hasMore) {
        val oldest = fresh.minOfOrNull { it.createdAt } ?: return@transaction
        clauses += "created_at >= ?"
        args += oldest.toString()
      }
      if (clauses.isEmpty()) {
        clearPendingRequests()
      } else {
        delete("pending_requests", clauses.joinToString(" AND "), args.toTypedArray())
      }
      upsertPendingRequests(fresh)
      upsertUsers(users)
      applied = true
    }
    return applied
  }

  fun upsertPendingRequests(requests: List<PendingRequestData>) {
    if (requests.isEmpty()) return
    writableDatabase.transaction {
      requests.forEach { request ->
        insertWithOnConflict(
          "pending_requests",
          null,
          request.toContentValues(),
          SQLiteDatabase.CONFLICT_REPLACE
        )
      }
    }
  }

  fun upsertPendingRequest(request: PendingRequestData) {
    writableDatabase.insertWithOnConflict(
      "pending_requests",
      null,
      request.toContentValues(),
      SQLiteDatabase.CONFLICT_REPLACE
    )
  }

  fun listPendingRequests(beforeTime: Long? = null, limit: Int = 20): List<PendingRequestData> {
    val clauses = mutableListOf<String>()
    val args = mutableListOf<String>()
    if (beforeTime != null) {
      clauses += "created_at < ?"
      args += beforeTime.toString()
    }
    val where = clauses.takeIf { it.isNotEmpty() }
      ?.joinToString(" AND ")
      ?.let { "WHERE $it" }
      .orEmpty()
    val sql = """
            SELECT * FROM pending_requests
            $where
            ORDER BY created_at DESC, request_id DESC
            LIMIT ?
        """.trimIndent()
    args += limit.coerceAtLeast(1)
      .toString()

    return readableDatabase.rawQuery(sql, args.toTypedArray())
      .use { cursor ->
        buildList {
          while (cursor.moveToNext()) {
            add(cursor.toPendingRequestData())
          }
        }
      }
  }

  fun removePendingRequest(requestId: Long) {
    writableDatabase.delete("pending_requests", "request_id = ?", arrayOf(requestId.toString()))
  }

  fun clearPendingRequests() {
    writableDatabase.delete("pending_requests", null, null)
  }

  fun replaceBlockedUsers(userIds: List<Int>) {
    writableDatabase.transaction {
      delete("blocked_users", null, null)
      userIds.forEach { userId ->
        insertWithOnConflict(
          "blocked_users",
          null,
          ContentValues()
            .apply { this.put("user_id", userId) },
          SQLiteDatabase.CONFLICT_REPLACE
        )
      }
    }
  }

  fun setBlockedUser(userId: Int, isBlocked: Boolean) {
    if (isBlocked) {
      writableDatabase.transaction {
        // Blocking cancels outstanding requests in both directions and preserves the contact.
        delete("pending_requests", "from_user_id = ? OR to_user_id = ?", arrayOf(userId.toString(), userId.toString()))
        insertWithOnConflict(
          "blocked_users",
          null,
          ContentValues()
            .apply { this.put("user_id", userId) },
          SQLiteDatabase.CONFLICT_REPLACE
        )
      }
    } else {
      writableDatabase.delete("blocked_users", "user_id = ?", arrayOf(userId.toString()))
    }
  }

  fun listBlockedUsers(): List<Int> {
    return readableDatabase.rawQuery(
      "SELECT user_id FROM blocked_users ORDER BY user_id",
      emptyArray()
    )
      .use { cursor ->
        buildList {
          while (cursor.moveToNext()) {
            add(cursor.getInt(0))
          }
        }
      }
  }

  fun upsertGroups(groups: List<GroupData>) {
    if (groups.isEmpty()) return
    writableDatabase.transaction {
      groups.forEach { group ->
        insertWithOnConflict(
          "groups",
          null,
          group.toContentValues(),
          SQLiteDatabase.CONFLICT_REPLACE
        )
      }
    }
  }

  fun upsertGroup(group: GroupData) {
    writableDatabase.insertWithOnConflict(
      "groups",
      null,
      group.toContentValues(),
      SQLiteDatabase.CONFLICT_REPLACE
    )
  }

  fun listGroups(): List<GroupData> {
    return readableDatabase.rawQuery(
      "SELECT * FROM groups ORDER BY name COLLATE NOCASE, group_id",
      emptyArray()
    )
      .use { cursor ->
        buildList {
          while (cursor.moveToNext()) {
            add(cursor.toGroupData())
          }
        }
      }
  }

  fun getGroup(groupId: Int): GroupData? {
    return readableDatabase.rawQuery(
      "SELECT * FROM groups WHERE group_id = ?",
      arrayOf(groupId.toString())
    )
      .use { cursor ->
        if (cursor.moveToFirst()) cursor.toGroupData() else null
      }
  }

  fun deleteGroup(groupId: Int) {
    writableDatabase.transaction {
      delete("group_members", "group_id = ?", arrayOf(groupId.toString()))
      delete("groups", "group_id = ?", arrayOf(groupId.toString()))
    }
  }

  fun updateGroupName(groupId: Int, name: String) {
    updateGroupField(groupId, "name", name)
  }

  fun updateGroupAvatar(groupId: Int, avatarURL: String) {
    updateGroupField(groupId, "avatar_url", avatarURL)
  }

  fun updateGroupDescription(groupId: Int, description: String) {
    updateGroupField(groupId, "description", description)
  }

  fun replaceGroupMembers(groupId: Int, members: List<GroupMemberData>) {
    writableDatabase.transaction {
      delete("group_members", "group_id = ?", arrayOf(groupId.toString()))
      members.forEach { member ->
        insertWithOnConflict(
          "group_members",
          null,
          member.toContentValues(groupId),
          SQLiteDatabase.CONFLICT_REPLACE
        )
      }
    }
  }

  fun listGroupMembers(groupId: Int): List<GroupMemberData> {
    return readableDatabase.rawQuery(
      """
            SELECT * FROM group_members
            WHERE group_id = ?
            ORDER BY role, display_name COLLATE NOCASE, user_id
            """.trimIndent(),
      arrayOf(groupId.toString())
    )
      .use { cursor ->
        buildList {
          while (cursor.moveToNext()) {
            add(cursor.toGroupMemberData())
          }
        }
      }
  }

  fun removeGroupMember(groupId: Int, userId: Int) {
    writableDatabase.delete(
      "group_members",
      "group_id = ? AND user_id = ?",
      arrayOf(groupId.toString(), userId.toString())
    )
  }

  fun upsertMediaFile(file: MediaFileData) {
    writableDatabase.insertWithOnConflict(
      "media_files",
      null,
      file.toContentValues(),
      SQLiteDatabase.CONFLICT_REPLACE
    )
  }

  fun getMediaFile(fileId: String): MediaFileData? {
    return readableDatabase.rawQuery(
      "SELECT * FROM media_files WHERE file_id = ?",
      arrayOf(fileId)
    )
      .use { cursor ->
        if (cursor.moveToFirst()) cursor.toMediaFileData() else null
      }
  }

  fun updateMediaPublicURL(fileId: String, publicURL: String) {
    val values = ContentValues()
      .apply {
        this.put("file_id", fileId)
        this.put("public_url", publicURL)
        this.put("updated_at", nextChangeVersion())
      }
    val updated = writableDatabase.update("media_files", values, "file_id = ?", arrayOf(fileId))
    if (updated == 0) {
      upsertMediaFile(
        MediaFileData(
          fileId = fileId,
          fileName = "",
          contentType = "",
          size = 0L,
          width = 0,
          height = 0,
          durationMs = 0L,
          thumbnailFileId = "",
          publicURL = publicURL
        )
      )
    }
  }

  // Invalidate in-flight HTTP history reads when a deletion commits, including multi-device updates.
  private val historyReads = mutableMapOf<Long, Any>()

  internal fun historyVersion(id: Long) = synchronized(database) { historyReads.getOrPut(id) { Any() } }

  internal fun acceptHistory(id: Long, version: Any, messages: List<MessageData>, users: List<ContactData> = emptyList()): Boolean =
    synchronized(database) {
      if (version !== historyReads[id]) {
        return@synchronized false
      }
      require(messages.all { id.toString() == it.conversationId })
      if (messages.isNotEmpty() || users.isNotEmpty()) {
        database.transaction {
          upsertUsers(users)
          messages.forEach { upsertMessage(it, this) }
        }
      }
      true
    }

  fun upsertMessages(messages: List<MessageData>) {
    if (messages.isEmpty()) return
    writableDatabase.transaction {
      messages.forEach { upsertMessage(it, this) }
    }
  }

  fun upsertMessage(message: MessageData) {
    writableDatabase.transaction {
      upsertMessage(message, this)
    }
  }

  fun listMessages(conversationId: Long, limit: Int = 50, beforeId: Long? = null): List<MessageData> {
    val clauses = mutableListOf("conversation_id = ?")
    val args = mutableListOf(conversationId.toString())
    if (beforeId != null) {
      clauses += "message_id < ?"
      args += beforeId.toString()
    }

    val sql = """
            SELECT * FROM messages
            WHERE ${clauses.joinToString(" AND ")}
            ORDER BY message_id DESC
            LIMIT ?
        """.trimIndent()
    args += limit.coerceAtLeast(1)
      .toString()

    return readableDatabase.rawQuery(sql, args.toTypedArray())
      .use { cursor ->
        buildList {
          while (cursor.moveToNext()) {
            add(cursor.toMessageData())
          }
        }
      }
  }

  internal fun unfinishedStreams(conversationId: Long?): List<Pair<Long, Long>> {
    val filter = if (null == conversationId) {
      ""
    } else {
      "AND m.conversation_id=?"
    }
    val args = if (null == conversationId) {
      emptyArray<String>()
    } else {
      arrayOf(conversationId.toString())
    }
    return readableDatabase.rawQuery(
      """
        SELECT m.conversation_id, m.message_id
        FROM messages m
        WHERE m.content_kind='stream' AND COALESCE(m.stream_phase,0)<${MessageStreamPhase.END.code}
          AND EXISTS (SELECT 1 FROM conversations c WHERE c.conversation_id=m.conversation_id AND c.deleted=0)
          $filter
        ORDER BY m.conversation_id, m.message_id
      """.trimIndent(),
      args
    )
      .collectRows { getLong(0) to getLong(1) }
  }

  // An HTTP snapshot can arrive after a delete, terminal push or a newer live delta.
  internal fun recoverStream(snapshot: MessageData): Boolean {
    var saved = false
    writableDatabase.transaction {
      val existing = rawQuery(
        """
          SELECT m.* FROM messages m JOIN conversations c USING(conversation_id)
          WHERE m.conversation_id=? AND m.message_id=? AND c.deleted=0
            AND m.content_kind='stream' AND COALESCE(m.stream_phase,0)<${MessageStreamPhase.END.code}
        """.trimIndent(),
        arrayOf(snapshot.conversationId, snapshot.messageId.toString())
      )
        .use { cursor ->
          if (cursor.moveToFirst()) {
            cursor.toMessageData()
          } else {
            null
          }
        } ?: return@transaction
      if (snapshot.senderId != existing.senderId) {
        return@transaction
      }
      val incoming = snapshot.content
      val message = when (incoming) {
        is MessageContent.Stream -> {
          val cached = existing.content as MessageContent.Stream
          if (!incoming.phase.isTerminal && (incoming.accumulatedText.isEmpty() ||
              incoming.accumulatedText.length < cached.accumulatedText.length ||
              incoming.sequence in 1 until cached.sequence)) {
            return@transaction
          }
          // GetMessage carries the full text, including any delta it also reports.
          snapshot.copy(content = incoming.copy(delta = ""))
        }
        MessageContent.Recalled  -> snapshot
        else                     -> return@transaction
      }
      upsertMessage(message, this)
      saved = true
    }
    return saved
  }

  fun listIncompleteStreamMessages(conversationId: Long, limit: Int = 20): List<MessageData> {
    return readableDatabase.rawQuery(
      """
            SELECT * FROM messages
            WHERE conversation_id = ?
              AND content_kind = 'stream'
              AND COALESCE(stream_phase, 0) < ${MessageStreamPhase.END.code}
            ORDER BY message_id DESC
            LIMIT ?
            """.trimIndent(),
      arrayOf(
        conversationId.toString(),
        limit.coerceIn(1, 100)
          .toString()
      )
    )
      .use { cursor ->
        buildList {
          while (cursor.moveToNext()) add(cursor.toMessageData())
        }
      }
  }

  fun upsertLocalMessage(message: LocalMessageData) {
    writableDatabase.transaction {
      insertWithOnConflict(
        "local_messages",
        null,
        message.toContentValues(),
        SQLiteDatabase.CONFLICT_REPLACE
      )
      ensureConversation(message.conversationId, this)
    }
  }

  fun enqueueNotificationReply(message: LocalMessageData) {
    writableDatabase.transaction {
      val receipt = ContentValues()
        .apply {
          this.put("client_message_id", message.clientMessageId)
          this.put("created_at", message.createdAt)
        }
      if (insertWithOnConflict("notification_actions", null, receipt, SQLiteDatabase.CONFLICT_IGNORE) != -1L) {
        insertWithOnConflict("local_messages", null, message.toContentValues(), SQLiteDatabase.CONFLICT_IGNORE)
        ensureConversation(message.conversationId, this)
      }
    }
  }

  fun listLocalMessages(conversationId: Long): List<LocalMessageData> {
    return readableDatabase.rawQuery(
      """
            SELECT * FROM local_messages
            WHERE conversation_id = ?
            ORDER BY created_at DESC, client_message_id DESC
            """.trimIndent(),
      arrayOf(conversationId.toString())
    )
      .use { cursor ->
        buildList {
          while (cursor.moveToNext()) {
            add(cursor.toLocalMessageData())
          }
        }
      }
  }

  fun getLocalMessage(clientMessageId: Long): LocalMessageData? {
    return readableDatabase.rawQuery(
      "SELECT * FROM local_messages WHERE client_message_id = ?",
      arrayOf(clientMessageId.toString())
    )
      .use { cursor ->
        if (cursor.moveToFirst()) cursor.toLocalMessageData() else null
      }
  }

  fun listPendingLocalMessageIds(): List<Long> = database.projection("pending")
    .collectRows { getLong(0) }

  fun markLocalMessageSending(clientMessageId: Long) = database.outbox("sending", clientMessageId)

  fun markLocalMessageSent(clientMessageId: Long, serverMessageId: Long) = database.outbox("sent", serverMessageId, clientMessageId)

  fun markLocalMessageFailed(clientMessageId: Long) = database.outbox("failed", clientMessageId)

  fun deleteLocalMessage(clientMessageId: Long) = database.outbox("remove", clientMessageId)

  fun editMessage(
    conversationId: Long,
    messageId: Long,
    text: String,
    entities: List<TextEntityData> = emptyList()
  ) {
    writableDatabase.transaction {
      val values = clearedMessageContentValues("text")
        .apply {
          this.put("text", text)
          this.put("text_entities", entities.encodeTextEntities())
          this.put("edited", 1)
        }
      update(
        "messages",
        values,
        "conversation_id = ? AND message_id = ?",
        arrayOf(conversationId.toString(), messageId.toString())
      )
      refreshConversationPreview(conversationId.toString(), this)
    }
  }

  fun recallMessage(conversationId: Long, messageId: Long) {
    writableDatabase.transaction {
      val values = clearedMessageContentValues("recalled")
        .apply {
          this.put("recalled", 1)
        }
      update(
        "messages",
        values,
        "conversation_id = ? AND message_id = ?",
        arrayOf(conversationId.toString(), messageId.toString())
      )
      refreshConversationPreview(conversationId.toString(), this)
    }
  }

  fun markConversationRead(conversationId: Long, lastReadMessageId: Long) {
    writableDatabase.transaction {
      ensureConversation(conversationId.toString(), this)
      execSQL("UPDATE conversations SET last_read_message_id = MAX(last_read_message_id, ?), updated_at = ? WHERE conversation_id = ?",
        arrayOf<Any>(lastReadMessageId, nextChangeVersion(), conversationId.toString()))
    }
  }

  fun applyConversationAction(
    conversationId: Long,
    action: ConversationActionType,
    clearMessages: Boolean,
    profilePeer: Int? = null,
    deleteThrough: Long? = null
  ): Boolean {
    var applied = true
    writableDatabase.transaction {
      if (null != deleteThrough && (getConversation(conversationId)?.lastMessageId ?: 0L) > deleteThrough) {
        // A newer incoming message wins over the in-flight HTTP response.
        if (clearMessages) {
          clearDelivered(conversationId, deleteThrough)
        }
        applied = false
        return@transaction
      }
      ensureConversation(conversationId.toString(), this)
      // The first mute creates a conversation on the server, even before the first message.
      // Populate only the empty local stub, leaving any existing synced identity untouched.
      if (null != profilePeer) {
        val contact = getPublicProfile(profilePeer)
        val title = contact?.let { it.nickname.ifBlank { it.username } }
        val values = ContentValues()
          .apply {
            this.put("conversation_type", ConversationType.CONVERSATION_TYPE_PRIVATE.number)
            this.put("peer_id", profilePeer)
            this.putNullable("display_name", title)
            this.putNullable("avatar_url", contact?.avatarURL)
          }
        update("conversations", values, "conversation_id = ? AND peer_id = 0", arrayOf(conversationId.toString()))
      }
      when (action) {
        ConversationActionType.CONVERSATION_ACTION_TYPE_MUTE ->
          updateConversationFlags(conversationId, isMuted = true, db = this)
        ConversationActionType.CONVERSATION_ACTION_TYPE_UNMUTE ->
          updateConversationFlags(conversationId, isMuted = false, db = this)
        ConversationActionType.CONVERSATION_ACTION_TYPE_DELETE -> {
          historyReads.remove(conversationId)
          updateConversationFlags(conversationId, deleted = true, db = this)
          if (clearMessages) {
            // Deleting the whole conversation with history also removes the local send queue.
            val args = arrayOf(conversationId.toString())
            delete("reaction_snapshots", "conversation_id = ?", args)
            delete("messages", "conversation_id = ?", args)
            delete("local_messages", "conversation_id = ?", args)
            refreshConversationPreview(conversationId.toString(), this)
          }
        }
        ConversationActionType.CONVERSATION_ACTION_TYPE_UNSPECIFIED,
        ConversationActionType.UNRECOGNIZED -> Unit
      }
    }
    return applied
  }

  fun deleteMessages(conversationId: Long, messageIds: List<Long>) {
    if (messageIds.isEmpty()) return
    writableDatabase.transaction {
      val placeholders = messageIds.joinToString(",") { "?" }
      val args = arrayOf(conversationId.toString()) + messageIds.map { it.toString() }
      historyReads.remove(conversationId)
      delete("reaction_snapshots", "conversation_id = ? AND message_id IN ($placeholders)", args)
      delete("messages", "conversation_id = ? AND message_id IN ($placeholders)", args)
      delete("local_messages", "conversation_id = ? AND server_message_id IN ($placeholders)", args)
      refreshConversationPreview(conversationId.toString(), this)
    }
  }

  fun deleteHistory(conversationId: Long, upToMessageId: Long) {
    if (0L < upToMessageId) {
      writableDatabase.transaction { clearDelivered(conversationId, upToMessageId) }
    }
  }

  private fun NativeDatabase.clearDelivered(conversationId: Long, upToMessageId: Long) {
    val args = arrayOf(conversationId.toString(), upToMessageId.toString())
    historyReads.remove(conversationId)
    delete("reaction_snapshots", "conversation_id = ? AND message_id <= ?", args)
    delete("messages", "conversation_id = ? AND message_id <= ?", args)
    // Drafts and unacknowledged sends are not part of the server-side history.
    delete("local_messages", "conversation_id = ? AND server_message_id > 0 AND server_message_id <= ?", args)
    refreshConversationPreview(conversationId.toString(), this)
  }

  fun searchMessages(
    query: String,
    conversationId: String?,
    limit: Int,
    offset: Int
  ): List<MessageSearchResultData> {
    if (query.isBlank()) return emptyList()

    val clauses = mutableListOf("(text LIKE ? ESCAPE '\\' OR fallback_text LIKE ? ESCAPE '\\' OR file_name LIKE ? ESCAPE '\\')")
    val literalQuery = query.trim()
      .replace("\\", "\\\\")
      .replace("%", "\\%")
      .replace("_", "\\_")
    val like = "%$literalQuery%"
    val args = mutableListOf(like, like, like)
    if (!conversationId.isNullOrBlank()) {
      clauses += "conversation_id = ?"
      args += conversationId
    }

    val sql = """
            SELECT conversation_id, message_id, sender_id, text, fallback_text, file_name, created_at
            FROM messages
            WHERE ${clauses.joinToString(" AND ")}
            ORDER BY created_at DESC, message_id DESC
            LIMIT ? OFFSET ?
        """.trimIndent()
    args += limit.coerceAtLeast(1)
      .toString()
    args += offset.coerceAtLeast(0)
      .toString()

    return readableDatabase.rawQuery(sql, args.toTypedArray())
      .use { cursor ->
        buildList {
          while (cursor.moveToNext()) {
            val fields = listOfNotNull(cursor.stringOrNull("text"), cursor.stringOrNull("fallback_text"), cursor.stringOrNull("file_name"))
            val snippet = fields.firstOrNull { it.contains(query.trim(), ignoreCase = true) }
              ?: fields.firstOrNull { it.isNotBlank() }
                .orEmpty()
            add(
              MessageSearchResultData(
                conversationId = cursor.getString(cursor.getColumnIndexOrThrow("conversation_id")),
                messageId = cursor.getLong(cursor.getColumnIndexOrThrow("message_id")),
                senderId = cursor.getInt(cursor.getColumnIndexOrThrow("sender_id")),
                textSnippet = snippet,
                createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("created_at"))
              )
            )
          }
        }
      }
  }

  fun messageCount(): Long {
    return readableDatabase.rawQuery("SELECT COUNT(*) FROM messages", emptyArray())
      .use { cursor ->
        if (cursor.moveToFirst()) cursor.getLong(0) else 0L
      }
  }

  fun clearAll() {
    database.dropBackup()
    writableDatabase.transaction {
      delete("notification_actions", null, null)
      historyReads.clear()
      delete("reaction_snapshots", null, null)
      delete("drafts", null, null)
      delete("media_files", null, null)
      delete("group_members", null, null)
      delete("groups", null, null)
      delete("agents_cache", null, null)
      delete("blocked_users", null, null)
      delete("pending_requests", null, null)
      delete("users_cache", null, null)
      delete("my_profile", null, null)
      delete("contacts", null, null)
      delete("local_messages", null, null)
      delete("messages", null, null)
      delete("conversations", null, null)
    }
  }

  fun clearSyncedData() {
    writableDatabase.transaction {
      historyReads.clear()
      delete("reaction_snapshots", null, null)
      delete("group_members", null, null)
      delete("groups", null, null)
      delete("agents_cache", null, null)
      delete("blocked_users", null, null)
      delete("pending_requests", null, null)
      delete("users_cache", null, null)
      delete("my_profile", null, null)
      delete("contacts", null, null)
      delete("messages", null, null)
      delete("conversations", null, null)
    }
  }

  private fun upsertConversation(conversation: ConversationData, db: NativeDatabase, expectedVersions: Map<String, Long>? = null) {
    val existing = db.rawQuery("SELECT * FROM conversation_profiles WHERE conversation_id = ?", arrayOf(conversation.conversationId))
      .use {
        if (it.moveToFirst()) Triple(it.toConversationData(), it.getLong(it.getColumnIndexOrThrow("updated_at")), it.getInt(it.getColumnIndexOrThrow("deleted"))) else null
      }
    val changedDuringFetch = expectedVersions != null && existing != null && expectedVersions[conversation.conversationId] != existing.second
    val old = existing?.first
    val preserveMessage = old != null && (changedDuringFetch || old.lastMessageId > conversation.lastMessageId)
    val values = ContentValues()
      .apply {
        this.put("conversation_id", conversation.conversationId)
        this.put("conversation_type", conversation.conversationType.number)
        this.put("peer_id", conversation.peerId)
        this.putNullable("display_name", conversation.displayName)
        this.putNullable("avatar_url", conversation.avatarURL)
        this.put("last_message_id", if (preserveMessage) old!!.lastMessageId else conversation.lastMessageId)
        this.put("last_message_time", if (preserveMessage) old!!.lastMessageTime else conversation.lastMessageTime)
        this.putNullable("last_message_content", if (preserveMessage) old!!.lastMessageContent else conversation.lastMessageContent)
        this.put("is_muted", (if (changedDuringFetch) old!!.isMuted else conversation.isMuted).toInt())
        this.put("last_read_message_id", maxOf(old?.lastReadMessageId ?: 0L, conversation.lastReadMessageId))
        this.put("deleted", if (changedDuringFetch) existing!!.third else 0)
        this.put("updated_at", nextChangeVersion())
      }
    db.insertWithOnConflict("conversations", null, values, SQLiteDatabase.CONFLICT_REPLACE)
  }

  private fun upsertMessage(message: MessageData, db: NativeDatabase) {
    message.reactions?.let { reaction ->
      val view = com.shared.v1.MessageReactionView.parseFrom(reaction.encoded)
      val old = getReactionState(message.conversationId, message.messageId)
        ?: io.github.kerynex.android.core.ReactionState(com.shared.v1.MessageReactionView.getDefaultInstance())
      saveReactionState(old.merge(view), db)
    }
    val resolvedMessage = if (message.content is MessageContent.Stream) {
      val existing = db.rawQuery(
        "SELECT * FROM messages WHERE conversation_id = ? AND message_id = ?",
        arrayOf(message.conversationId, message.messageId.toString())
      )
        .use { cursor ->
          if (cursor.moveToFirst()) cursor.toMessageData() else null
        }
      message.copy(
        content = mergeStreamContent(existing?.content as? MessageContent.Stream, message.content),
        threadRootId = message.threadRootId ?: existing?.threadRootId,
        replyToMessageId = message.replyToMessageId ?: existing?.replyToMessageId,
        replyContext = message.replyContext ?: existing?.replyContext,
        createdAt = message.createdAt.takeIf { it > 0 } ?: existing?.createdAt ?: 0L
      )
    } else {
      message
    }

    val valuesMessage = resolvedMessage.toContentValues()
    if (0L == resolvedMessage.clientMessageId && 0 < resolvedMessage.senderId) {
      // Older history responses may omit an ID already learned from the live push.
      db.rawQuery(
        "SELECT client_message_id FROM messages WHERE conversation_id=? AND message_id=? AND sender_id=?",
        arrayOf(resolvedMessage.conversationId, resolvedMessage.messageId.toString(), resolvedMessage.senderId.toString())
      )
        .use { cursor ->
          if (cursor.moveToFirst()) {
            valuesMessage.put("client_message_id", cursor.getLong(0))
          }
        }
    }
    db.insertWithOnConflict("messages", null, valuesMessage, SQLiteDatabase.CONFLICT_REPLACE)

    val conversationId = resolvedMessage.conversationId
    val existing = db.rawQuery(
      "SELECT last_message_id FROM conversations WHERE conversation_id = ?",
      arrayOf(conversationId)
    )
      .use { cursor ->
        if (cursor.moveToFirst()) cursor.getLong(0) else null
      }

    if (existing == null) {
      insertStubConversation(resolvedMessage, db)
    } else if (resolvedMessage.messageId >= existing) {
      val values = ContentValues()
        .apply {
          this.put("last_message_id", resolvedMessage.messageId)
          this.put("last_message_time", resolvedMessage.createdAt)
          this.put("last_message_content", resolvedMessage.previewText())
          // Replaying the same message (including stream updates) must not resurrect a hidden chat.
          if (resolvedMessage.messageId > existing) {
            this.put("deleted", 0)
          }
          this.put("updated_at", nextChangeVersion())
        }
      db.update("conversations", values, "conversation_id = ?", arrayOf(conversationId))
    }
  }

  private fun insertStubConversation(message: MessageData, db: NativeDatabase) {
    val values = ContentValues()
      .apply {
        this.put("conversation_id", message.conversationId)
        this.put("conversation_type", 0)
        this.put("peer_id", 0)
        this.putNull("display_name")
        this.putNull("avatar_url")
        this.put("last_message_id", message.messageId)
        this.put("last_message_time", message.createdAt)
        this.put("last_message_content", message.previewText())
        this.put("is_muted", 0)
        this.put("last_read_message_id", 0L)
        this.put("deleted", 0)
        this.put("updated_at", nextChangeVersion())
      }
    db.insertWithOnConflict("conversations", null, values, SQLiteDatabase.CONFLICT_IGNORE)
  }

  private fun ensureConversation(conversationId: String, db: NativeDatabase) {
    val exists = db.rawQuery(
      "SELECT 1 FROM conversations WHERE conversation_id = ?",
      arrayOf(conversationId)
    )
      .use { it.moveToFirst() }
    if (exists) return

    val values = ContentValues()
      .apply {
        this.put("conversation_id", conversationId)
        this.put("conversation_type", 0)
        this.put("peer_id", 0)
        this.putNull("display_name")
        this.putNull("avatar_url")
        this.put("last_message_id", 0L)
        this.put("last_message_time", 0L)
        this.putNull("last_message_content")
        this.put("is_muted", 0)
        this.put("last_read_message_id", 0L)
        this.put("deleted", 0)
        this.put("updated_at", nextChangeVersion())
      }
    db.insert("conversations", null, values)
  }

  private fun updateConversationFlags(
    conversationId: Long,
    isMuted: Boolean? = null,
    deleted: Boolean? = null,
    db: NativeDatabase
  ) {
    val values = ContentValues()
      .apply {
        isMuted?.let { this.put("is_muted", it.toInt()) }
        deleted?.let { this.put("deleted", it.toInt()) }
        this.put("updated_at", nextChangeVersion())
      }
    db.update("conversations", values, "conversation_id = ?", arrayOf(conversationId.toString()))
  }

  private fun refreshConversationPreview(conversationId: String, db: NativeDatabase) {
    val latest = db.rawQuery(
      """
            SELECT * FROM messages
            WHERE conversation_id = ?
            ORDER BY message_id DESC
            LIMIT 1
            """.trimIndent(),
      arrayOf(conversationId)
    )
      .use { cursor ->
        if (cursor.moveToFirst()) cursor.toMessageData() else null
      }

    val values = ContentValues()
      .apply {
        this.put("last_message_id", latest?.messageId ?: 0L)
        this.put("last_message_time", latest?.createdAt ?: 0L)
        this.putNullable("last_message_content", latest?.previewText())
        this.put("updated_at", nextChangeVersion())
      }
    db.update("conversations", values, "conversation_id = ?", arrayOf(conversationId))
  }

  private fun MessageData.toContentValues(): ContentValues {
    return ContentValues()
      .apply {
        this.put("conversation_id", conversationId)
        this.put("message_id", messageId)
        this.put("client_message_id", clientMessageId)
        this.putNullable("metadata", metadata.takeIf { it.isNotEmpty() }
          ?.let { JSONObject(it)
            .toString() })
        this.putNullable("updated_at", updatedAt)
        this.put("sender_id", senderId)
        this.put("content_kind", content.kind)
        this.putNullable("text", content.textValue)
        this.putNullable("file_id", content.fileIdValue)
        this.putNullable("thumbnail_file_id", content.thumbnailFileIdValue)
        this.putNullable("transcript", content.transcriptValue)
        this.putNullable("file_name", content.fileNameValue)
        this.putNullable("file_size", content.fileSizeValue)
        this.putNullable("mime_type", content.mimeTypeValue)
        this.putNullable("width", content.widthValue)
        this.putNullable("height", content.heightValue)
        this.putNullable("duration", content.durationValue)
        this.putNullable("card_json", content.cardJsonValue)
        this.putNullable("fallback_text", content.fallbackValue)
        this.putNullable("text_entities", (content as? MessageContent.Text)?.entities?.encodeTextEntities())
        this.putNullable("stream_phase", content.streamPhaseValue)
        this.putNullable("stream_seq", content.streamSequenceValue)
        this.putNullable("stream_content_type", content.streamContentTypeValue)
        this.putNullable("stream_error_message", content.streamErrorMessageValue)
        this.putNullable("thread_root_id", threadRootId)
        this.putNullable("reply_to_message_id", replyToMessageId)
        this.putNullable("reply_sender_id", replyContext?.senderId)
        this.putNullable("reply_sender_nickname", replyContext?.senderNickname)
        this.putNullable("reply_content_preview", replyContext?.contentPreview)
        this.put("created_at", createdAt)
        this.put("edited", edited.toInt())
        this.put("recalled", recalled.toInt())
      }
  }

  private fun LocalMessageData.toContentValues(): ContentValues {
    return ContentValues()
      .apply {
        this.put("client_message_id", clientMessageId)
        this.put("conversation_id", conversationId)
        this.putNullable("server_message_id", serverMessageId)
        this.put("sender_id", senderId)
        this.put("content_kind", content.kind)
        this.putNullable("text", content.textValue)
        this.putNullable("file_id", content.fileIdValue)
        this.putNullable("thumbnail_file_id", content.thumbnailFileIdValue)
        this.putNullable("transcript", content.transcriptValue)
        this.putNullable("file_name", content.fileNameValue)
        this.putNullable("file_size", content.fileSizeValue)
        this.putNullable("mime_type", content.mimeTypeValue)
        this.putNullable("width", content.widthValue)
        this.putNullable("height", content.heightValue)
        this.putNullable("duration", content.durationValue)
        this.putNullable("card_json", content.cardJsonValue)
        this.putNullable("fallback_text", content.fallbackValue)
        this.putNullable("text_entities", (content as? MessageContent.Text)?.entities?.encodeTextEntities())
        this.putNullable("reply_to_message_id", replyToMessageId)
        this.put("created_at", createdAt)
        this.put("send_state", sendState.code)
      }
  }

  private fun clearedMessageContentValues(contentKind: String): ContentValues {
    return ContentValues()
      .apply {
        this.put("content_kind", contentKind)
        this.putNull("text")
        this.putNull("file_id")
        this.putNull("thumbnail_file_id")
        this.putNull("transcript")
        this.putNull("file_name")
        this.putNull("file_size")
        this.putNull("mime_type")
        this.putNull("width")
        this.putNull("height")
        this.putNull("duration")
        this.putNull("card_json")
        this.putNull("fallback_text")
        this.putNull("text_entities")
        this.putNull("stream_phase")
        this.putNull("stream_seq")
        this.putNull("stream_content_type")
        this.putNull("stream_error_message")
      }
  }

  private fun ContactData.toContentValues(): ContentValues {
    return ContentValues()
      .apply {
        this.put("user_id", userId)
        this.put("username", username)
        this.put("nickname", nickname)
        this.put("avatar_url", avatarURL)
        this.putNullable("alias", alias)
        this.put("updated_at", nextChangeVersion())
      }
  }

  private fun ProfileData.toContentValues(): ContentValues {
    return ContentValues()
      .apply {
        this.put("user_id", userId)
        this.put("username", username)
        this.put("nickname", nickname)
        this.put("avatar_url", avatarURL)
        this.put("signature", signature)
        this.putNullable("phone", phone)
        this.putNullable("email", email)
        this.put("updated_at", nextChangeVersion())
      }
  }

  private fun ProfileData.toUserCacheContentValues(): ContentValues {
    return ContentValues()
      .apply {
        this.put("user_id", userId)
        this.put("username", username)
        this.put("nickname", nickname)
        this.put("avatar_url", avatarURL)
        this.put("signature", signature)
        this.put("updated_at", nextChangeVersion())
      }
  }

  private fun ContactData.toUserCacheContentValues(): ContentValues {
    return ContentValues()
      .apply {
        this.put("user_id", userId)
        this.put("username", username)
        this.put("nickname", nickname)
        this.put("avatar_url", avatarURL)
        this.put("signature", signature)
        this.put("updated_at", nextChangeVersion())
      }
  }

  private fun AgentInfoData.toContentValues(featured: Boolean, mine: Boolean): ContentValues {
    return ContentValues()
      .apply {
        this.put("user_id", userId)
        this.put("username", username)
        this.put("nickname", nickname)
        this.put("avatar_url", avatarURL)
        this.put("signature", signature)
        this.put("is_system_agent", isSystemAgent.toInt())
        this.put("mini_app_enabled", miniAppEnabled.toInt())
        this.put("mini_app_url", miniAppURL)
        this.put("mini_app_permissions", miniAppPermissions)
        this.put("commands", commands.toJsonString())
        this.put("created_at", createdAt)
        this.put("status", status)
        this.put("is_featured", featured.toInt())
        this.put("is_mine", mine.toInt())
        this.put("updated_at", nextChangeVersion())
      }
  }

  private fun PendingRequestData.toContentValues(): ContentValues {
    return ContentValues()
      .apply {
        this.put("request_id", requestId)
        this.put("from_user_id", fromUserId)
        this.put("to_user_id", toUserId)
        this.putNullable("message", message)
        this.put("status", status)
        this.put("created_at", createdAt)
      }
  }

  private fun GroupData.toContentValues(): ContentValues {
    return ContentValues()
      .apply {
        this.put("group_id", groupId)
        this.put("name", name)
        this.put("avatar_url", avatarURL)
        this.put("description", description)
        this.put("owner_id", ownerId)
        this.put("status", status)
        this.put("updated_at", nextChangeVersion())
      }
  }

  private fun GroupMemberData.toContentValues(groupId: Int): ContentValues {
    return ContentValues()
      .apply {
        this.put("group_id", groupId)
        this.put("user_id", userId)
        this.put("role", role.number)
        this.put("joined_at", joinedAt)
        this.put("display_name", displayName)
      }
  }

  private fun MediaFileData.toContentValues(): ContentValues {
    return ContentValues()
      .apply {
        this.put("file_id", fileId)
        this.put("file_name", fileName)
        this.put("content_type", contentType)
        this.put("size", size)
        this.put("width", width)
        this.put("height", height)
        this.put("duration_ms", durationMs)
        this.put("thumbnail_file_id", thumbnailFileId)
        this.put("public_url", publicURL)
        this.put("updated_at", nextChangeVersion())
      }
  }

  private fun updateGroupField(groupId: Int, field: String, value: String) {
    val values = ContentValues()
      .apply {
        this.put(field, value)
        this.put("updated_at", nextChangeVersion())
      }
    writableDatabase.update("groups", values, "group_id = ?", arrayOf(groupId.toString()))
  }

  private fun Cursor.toConversationData(): ConversationData {
    return ConversationData(
      conversationId = getString(getColumnIndexOrThrow("conversation_id")),
      conversationType = ConversationType.forNumber(
        getInt(getColumnIndexOrThrow("conversation_type"))
      ) ?: ConversationType.CONVERSATION_TYPE_UNSPECIFIED,
      peerId = getInt(getColumnIndexOrThrow("peer_id")),
      displayName = stringOrNull("title"),
      avatarURL = stringOrNull("avatar_url"),
      lastMessageId = getLong(getColumnIndexOrThrow("last_message_id")),
      lastMessageTime = getLong(getColumnIndexOrThrow("last_message_time")),
      lastMessageContent = stringOrNull("last_message_content"),
      isMuted = int("is_muted") == 1,
      lastReadMessageId = getLong(getColumnIndexOrThrow("last_read_message_id"))
    )
  }


  private fun Cursor.toContactData(): ContactData {
    return ContactData(
      userId = getInt(getColumnIndexOrThrow("user_id")),
      username = getString(getColumnIndexOrThrow("username")),
      nickname = getString(getColumnIndexOrThrow("nickname")),
      avatarURL = getString(getColumnIndexOrThrow("avatar_url")),
      alias = stringOrNull("alias")
    )
  }


  private fun Cursor.toProfileData(): ProfileData {
    return ProfileData(
      userId = getInt(getColumnIndexOrThrow("user_id")),
      username = getString(getColumnIndexOrThrow("username")),
      nickname = getString(getColumnIndexOrThrow("nickname")),
      avatarURL = getString(getColumnIndexOrThrow("avatar_url")),
      signature = getString(getColumnIndexOrThrow("signature")),
      phone = stringOrNull("phone"),
      email = stringOrNull("email")
    )
  }

  private fun Cursor.toUserCacheContactData(): ContactData {
    return ContactData(
      userId = getInt(getColumnIndexOrThrow("user_id")),
      username = getString(getColumnIndexOrThrow("username")),
      nickname = getString(getColumnIndexOrThrow("nickname")),
      avatarURL = getString(getColumnIndexOrThrow("avatar_url")),
      alias = null,
      signature = getString(getColumnIndexOrThrow("signature"))
    )
  }

  private fun Cursor.toAgentInfoData(): AgentInfoData {
    return AgentInfoData(
      userId = getInt(getColumnIndexOrThrow("user_id")),
      username = getString(getColumnIndexOrThrow("username")),
      nickname = getString(getColumnIndexOrThrow("nickname")),
      avatarURL = getString(getColumnIndexOrThrow("avatar_url")),
      signature = getString(getColumnIndexOrThrow("signature")),
      isSystemAgent = int("is_system_agent") == 1,
      miniAppEnabled = int("mini_app_enabled") == 1,
      miniAppURL = getString(getColumnIndexOrThrow("mini_app_url")),
      miniAppPermissions = getInt(getColumnIndexOrThrow("mini_app_permissions")),
      commands = stringOrNull("commands")
        .orEmpty()
        .toAgentCommands(),
      createdAt = getLong(getColumnIndexOrThrow("created_at")),
      status = getInt(getColumnIndexOrThrow("status"))
    )
  }

  private fun Cursor.toPendingRequestData(): PendingRequestData {
    return PendingRequestData(
      requestId = getLong(getColumnIndexOrThrow("request_id")),
      fromUserId = getInt(getColumnIndexOrThrow("from_user_id")),
      toUserId = getInt(getColumnIndexOrThrow("to_user_id")),
      message = stringOrNull("message"),
      status = getInt(getColumnIndexOrThrow("status")),
      createdAt = getLong(getColumnIndexOrThrow("created_at"))
    )
  }


  private fun Cursor.toGroupData(): GroupData {
    return GroupData(
      groupId = getInt(getColumnIndexOrThrow("group_id")),
      name = getString(getColumnIndexOrThrow("name")),
      avatarURL = getString(getColumnIndexOrThrow("avatar_url")),
      description = getString(getColumnIndexOrThrow("description")),
      ownerId = getInt(getColumnIndexOrThrow("owner_id")),
      status = getInt(getColumnIndexOrThrow("status"))
    )
  }


  private fun Cursor.toGroupMemberData(): GroupMemberData {
    return GroupMemberData(
      userId = getInt(getColumnIndexOrThrow("user_id")),
      role = MemberRole.forNumber(getInt(getColumnIndexOrThrow("role")))
        ?: MemberRole.MEMBER_ROLE_UNSPECIFIED,
      joinedAt = getLong(getColumnIndexOrThrow("joined_at")),
      displayName = getString(getColumnIndexOrThrow("display_name"))
    )
  }

  private fun Cursor.toMediaFileData(): MediaFileData {
    return MediaFileData(
      fileId = getString(getColumnIndexOrThrow("file_id")),
      fileName = getString(getColumnIndexOrThrow("file_name")),
      contentType = getString(getColumnIndexOrThrow("content_type")),
      size = getLong(getColumnIndexOrThrow("size")),
      width = getInt(getColumnIndexOrThrow("width")),
      height = getInt(getColumnIndexOrThrow("height")),
      durationMs = getLong(getColumnIndexOrThrow("duration_ms")),
      thumbnailFileId = getString(getColumnIndexOrThrow("thumbnail_file_id")),
      publicURL = getString(getColumnIndexOrThrow("public_url"))
    )
  }

  private fun Cursor.toMessageData(): MessageData {
    return MessageData(
      clientMessageId = getLong(getColumnIndexOrThrow("client_message_id")),
      metadata = stringOrNull("metadata")
        ?.let { value ->
          val fields = JSONObject(value)
          fields.keys()
            .asSequence()
            .associateWith { fields.getString(it) }
        }
        .orEmpty(),
      updatedAt = longOrNull("updated_at"),
      conversationId = getString(getColumnIndexOrThrow("conversation_id")),
      messageId = getLong(getColumnIndexOrThrow("message_id")),
      senderId = getInt(getColumnIndexOrThrow("sender_id")),
      content = toMessageContent(),
      threadRootId = longOrNull("thread_root_id"),
      replyToMessageId = longOrNull("reply_to_message_id"),
      replyContext = toMessageReplyContextData(),
      createdAt = getLong(getColumnIndexOrThrow("created_at")),
      edited = int("edited") == 1,
      recalled = int("recalled") == 1,
      reactions = if (0 <= getColumnIndex("reaction_data")) {
        getBlob(getColumnIndexOrThrow("reaction_data"))
          ?.let { com.shared.v1.MessageReactionView.parseFrom(it)
            .toReactionData() }
      } else {
        getReactionState(getString(getColumnIndexOrThrow("conversation_id")), getLong(getColumnIndexOrThrow("message_id")))?.view
          ?.toReactionData()
      }
    )
  }


  private fun Cursor.toMessageReplyContextData(): MessageReplyContextData? {
    val messageId = longOrNull("reply_to_message_id") ?: return null
    return MessageReplyContextData(
      messageId = messageId,
      senderId = intOrNull("reply_sender_id") ?: 0,
      senderNickname = stringOrNull("reply_sender_nickname")
        .orEmpty(),
      contentPreview = stringOrNull("reply_content_preview")
        .orEmpty()
    )
  }

  private fun Cursor.toLocalMessageData(): LocalMessageData {
    return LocalMessageData(
      clientMessageId = getLong(getColumnIndexOrThrow("client_message_id")),
      conversationId = getString(getColumnIndexOrThrow("conversation_id")),
      serverMessageId = longOrNull("server_message_id"),
      senderId = getInt(getColumnIndexOrThrow("sender_id")),
      content = toMessageContent(),
      replyToMessageId = longOrNull("reply_to_message_id"),
      createdAt = getLong(getColumnIndexOrThrow("created_at")),
      sendState = MessageSendState.fromCode(getInt(getColumnIndexOrThrow("send_state")))
    )
  }




  private fun messageContent(
    contentKind: String,
    text: String?,
    textEntities: String?,
    fileId: String?,
    thumbnailFileId: String?,
    transcript: String?,
    fileName: String?,
    fileSize: Long?,
    mimeType: String?,
    width: Int?,
    height: Int?,
    duration: Int?,
    cardJson: String?,
    fallbackText: String?,
    streamPhase: Int?,
    streamSequence: Int?,
    streamContentType: String?,
    streamErrorMessage: String?
  ): MessageContent = when (contentKind) {
    "text" -> MessageContent.Text(text.orEmpty(), textEntities.decodeTextEntities())
    "image" -> MessageContent.Image(
      fileId.orEmpty(), width ?: 0, height ?: 0, fileSize ?: 0L, mimeType.orEmpty(), thumbnailFileId.orEmpty()
    )
    "audio" -> MessageContent.Audio(fileId.orEmpty(), duration ?: 0, fileSize ?: 0L, transcript)
    "video" -> MessageContent.Video(
      fileId.orEmpty(),
      duration ?: 0,
      width ?: 0,
      height ?: 0,
      thumbnailFileId.orEmpty(),
      fileSize ?: 0L
    )
    "file" -> MessageContent.File(fileId.orEmpty(), fileName.orEmpty(), fileSize ?: 0L, mimeType.orEmpty())
    "markdown" -> MessageContent.Markdown(text.orEmpty())
    "card" -> MessageContent.Card(cardJson.orEmpty(), fallbackText.orEmpty())
    "stream" -> MessageContent.Stream(
      phase = MessageStreamPhase.fromCode(streamPhase ?: 0),
      sequence = streamSequence ?: 0,
      contentType = streamContentType.orEmpty(),
      accumulatedText = text.orEmpty(),
      errorMessage = streamErrorMessage
    )
    "group_event" -> text.toGroupEvent()
    "recalled" -> MessageContent.Recalled
    else -> MessageContent.Unknown
  }

  private fun Cursor.toMessageContent(): MessageContent {
    return when (stringOrNull("content_kind")) {
      "text" -> MessageContent.Text(stringOrNull("text")
        .orEmpty(), stringOrNull("text_entities")
          .decodeTextEntities())
      "image" -> MessageContent.Image(
        fileId = stringOrNull("file_id")
          .orEmpty(),
        width = intOrNull("width") ?: 0,
        height = intOrNull("height") ?: 0,
        sizeBytes = longOrNull("file_size") ?: 0L,
        format = stringOrNull("mime_type").orEmpty(),
        thumbnailFileId = stringOrNull("thumbnail_file_id").orEmpty()
      )
      "audio" -> MessageContent.Audio(
        fileId = stringOrNull("file_id")
          .orEmpty(),
        durationMs = intOrNull("duration") ?: 0,
        sizeBytes = longOrNull("file_size") ?: 0L,
        transcript = stringOrNull("transcript")
      )
      "video" -> MessageContent.Video(
        fileId = stringOrNull("file_id")
          .orEmpty(),
        durationMs = intOrNull("duration") ?: 0,
        width = intOrNull("width") ?: 0,
        height = intOrNull("height") ?: 0,
        thumbnailFileId = stringOrNull("thumbnail_file_id")
          .orEmpty(),
        sizeBytes = longOrNull("file_size") ?: 0L
      )
      "file" -> MessageContent.File(
        fileId = stringOrNull("file_id")
          .orEmpty(),
        name = stringOrNull("file_name")
          .orEmpty(),
        size = longOrNull("file_size") ?: 0L,
        mimeType = stringOrNull("mime_type")
          .orEmpty()
      )
      "markdown" -> MessageContent.Markdown(stringOrNull("text")
        .orEmpty())
      "card" -> MessageContent.Card(
        json = stringOrNull("card_json")
          .orEmpty(),
        fallbackText = stringOrNull("fallback_text")
          .orEmpty()
      )
      "stream" -> MessageContent.Stream(
        phase = MessageStreamPhase.fromCode(intOrNull("stream_phase") ?: 0),
        sequence = intOrNull("stream_seq") ?: 0,
        contentType = stringOrNull("stream_content_type")
          .orEmpty(),
        accumulatedText = stringOrNull("text")
          .orEmpty(),
        errorMessage = stringOrNull("stream_error_message")
      )
      "group_event" -> stringOrNull("text")
        .toGroupEvent()
      "recalled" -> MessageContent.Recalled
      else -> MessageContent.Unknown
    }
  }

  private val MessageContent.kind: String
    get() = when (this) {
      is MessageContent.Text -> "text"
      is MessageContent.Image -> "image"
      is MessageContent.Audio -> "audio"
      is MessageContent.Video -> "video"
      is MessageContent.File -> "file"
      is MessageContent.Markdown -> "markdown"
      is MessageContent.Card -> "card"
      is MessageContent.Stream -> "stream"
      is MessageContent.GroupEvent -> "group_event"
      MessageContent.Recalled -> "recalled"
      MessageContent.Unknown -> "unknown"
    }

  private val MessageContent.textValue: String?
    get() = when (this) {
      is MessageContent.Text -> text
      is MessageContent.Markdown -> text
      is MessageContent.Stream -> accumulatedText
      is MessageContent.GroupEvent -> toStorageJson()
      else -> null
    }

  private val MessageContent.fileIdValue: String?
    get() = when (this) {
      is MessageContent.Image -> fileId
      is MessageContent.Audio -> fileId
      is MessageContent.Video -> fileId
      is MessageContent.File -> fileId
      else -> null
    }

  private val MessageContent.fileNameValue: String?
    get() = if (this is MessageContent.File) name else null

  private val MessageContent.fileSizeValue: Long?
    get() = when (this) {
      is MessageContent.File -> size
      is MessageContent.Image -> sizeBytes
      is MessageContent.Audio -> sizeBytes
      is MessageContent.Video -> sizeBytes
      else -> null
    }

  private val MessageContent.thumbnailFileIdValue: String?
    get() = when (this) {
      is MessageContent.Image -> thumbnailFileId
      is MessageContent.Video -> thumbnailFileId
      else -> null
    }

  private val MessageContent.transcriptValue: String?
    get() = (this as? MessageContent.Audio)?.transcript

  private val MessageContent.mimeTypeValue: String?
    get() = when (this) {
      is MessageContent.Image -> format
      is MessageContent.File -> mimeType
      else -> null
    }

  private val MessageContent.widthValue: Int?
    get() = when (this) {
      is MessageContent.Image -> width
      is MessageContent.Video -> width
      else -> null
    }

  private val MessageContent.heightValue: Int?
    get() = when (this) {
      is MessageContent.Image -> height
      is MessageContent.Video -> height
      else -> null
    }

  private val MessageContent.durationValue: Int?
    get() = when (this) {
      is MessageContent.Audio -> durationMs
      is MessageContent.Video -> durationMs
      else -> null
    }

  private fun MessageContent.GroupEvent.toStorageJson(): String = JSONObject()
    .apply {
      this.put("group_id", groupId)
      this.put("type", type.name)
      this.put("member_ids", JSONArray(memberIds))
      inviterId?.let { this.put("inviter_id", it) }
      operatorId?.let { this.put("operator_id", it) }
      changedField?.let { this.put("changed_field", it) }
    }
    .toString()

  private fun String?.toGroupEvent(): MessageContent.GroupEvent = runCatching {
    val json = JSONObject(this.orEmpty())
    val members = json.optJSONArray("member_ids")
    MessageContent.GroupEvent(
      groupId = json.optInt("group_id"),
      type = runCatching {
        io.github.kerynex.android.core.GroupEventType.valueOf(json.optString("type"))
      }
        .getOrDefault(io.github.kerynex.android.core.GroupEventType.UNKNOWN),
      memberIds = buildList {
        if (members != null) {
          for (index in 0 until members.length()) add(members.optInt(index))
        }
      },
      inviterId = json.optInt("inviter_id")
        .takeIf { json.has("inviter_id") },
      operatorId = json.optInt("operator_id")
        .takeIf { json.has("operator_id") },
      changedField = json.optString("changed_field")
        .takeIf { it.isNotBlank() }
    )
  }
    .getOrElse {
      MessageContent.GroupEvent(0, io.github.kerynex.android.core.GroupEventType.UNKNOWN)
    }

  private val MessageContent.cardJsonValue: String?
    get() = if (this is MessageContent.Card) json else null

  private val MessageContent.fallbackValue: String?
    get() = if (this is MessageContent.Card) fallbackText else null

  private val MessageContent.streamPhaseValue: Int?
    get() = (this as? MessageContent.Stream)?.phase?.code

  private val MessageContent.streamSequenceValue: Int?
    get() = (this as? MessageContent.Stream)?.sequence

  private val MessageContent.streamContentTypeValue: String?
    get() = (this as? MessageContent.Stream)?.contentType

  private val MessageContent.streamErrorMessageValue: String?
    get() = (this as? MessageContent.Stream)?.errorMessage

  private fun List<AgentCommandData>.toJsonString(): String {
    val array = JSONArray()
    forEach { command ->
      array.put(
        JSONObject()
          .put("command", command.command)
          .put("description", command.description)
      )
    }
    return array.toString()
  }

  private fun String.toAgentCommands(): List<AgentCommandData> {
    if (isBlank()) return emptyList()
    return runCatching {
      val array = JSONArray(this)
      buildList {
        for (index in 0 until array.length()) {
          val item = array.getJSONObject(index)
          add(
            AgentCommandData(
              command = item.optString("command"),
              description = item.optString("description")
            )
          )
        }
      }
    }
      .getOrDefault(emptyList())
  }

  private fun Boolean.toInt(): Int = if (this) 1 else 0

  private fun Cursor.int(name: String): Int = getInt(getColumnIndexOrThrow(name))

  private fun Cursor.stringOrNull(name: String): String? {
    val index = getColumnIndexOrThrow(name)
    return if (isNull(index)) null else getString(index)
  }

  private fun Cursor.longOrNull(name: String): Long? {
    val index = getColumnIndexOrThrow(name)
    return if (isNull(index)) null else getLong(index)
  }

  private fun Cursor.intOrNull(name: String): Int? {
    val index = getColumnIndexOrThrow(name)
    return if (isNull(index)) null else getInt(index)
  }

  private fun ContentValues.putNullable(name: String, value: String?) {
    if (value == null) putNull(name) else put(name, value)
  }

  private fun ContentValues.putNullable(name: String, value: Long?) {
    if (value == null) putNull(name) else put(name, value)
  }

  private fun ContentValues.putNullable(name: String, value: Int?) {
    if (value == null) putNull(name) else put(name, value)
  }

  private companion object {
    val changeVersion = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
    fun nextChangeVersion(): Long = changeVersion.updateAndGet { maxOf(it + 1, System.currentTimeMillis()) }
  }
}
