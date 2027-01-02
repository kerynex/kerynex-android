package io.github.kerynex.android.base

import io.github.kerynex.android.modules.agents.AgentAdminPresenter
import io.github.kerynex.android.modules.agents.AgentsPresenter
import io.github.kerynex.android.modules.chat.ChatPresenter
import io.github.kerynex.android.modules.chat.ReactionsPresenter
import io.github.kerynex.android.modules.contacts.ContactsPresenter
import io.github.kerynex.android.modules.conversations.ConversationListPresenter
import io.github.kerynex.android.modules.friends.FriendRequestsPresenter
import io.github.kerynex.android.modules.groups.CreateGroupPresenter
import io.github.kerynex.android.modules.groups.GroupDetailPresenter
import io.github.kerynex.android.modules.login.LoginPresenter
import io.github.kerynex.android.modules.main.ConnectionPresenter
import io.github.kerynex.android.modules.profile.EditProfilePresenter
import io.github.kerynex.android.modules.profile.ProfilePresenter
import io.github.kerynex.android.modules.profile.UserProfilePresenter
import io.github.kerynex.android.modules.search.SearchPresenter
import io.github.kerynex.android.modules.settings.AccountSecurityPresenter
import io.github.kerynex.android.modules.settings.BlockedUsersPresenter
import io.github.kerynex.android.modules.settings.DevicesPresenter
import io.github.kerynex.android.modules.settings.LanguageSettingsPresenter
import io.github.kerynex.android.modules.settings.NotificationSettingsPresenter
import javax.inject.Inject
import javax.inject.Provider

class Providers @Inject constructor(
  val activity: Provider<io.github.kerynex.android.client.ActivityApi>,
  val agentAdmin: AgentAdminPresenter.Factory,
  val agents: Provider<AgentsPresenter>,
  val chat: ChatPresenter.Factory,
  val reactions: Provider<ReactionsPresenter>,
  val contacts: Provider<ContactsPresenter>,
  val conversationList: Provider<ConversationListPresenter>,
  val friendRequests: Provider<FriendRequestsPresenter>,
  val createGroup: Provider<CreateGroupPresenter>,
  val groupDetail: GroupDetailPresenter.Factory,
  val login: Provider<LoginPresenter>,
  val connection: Provider<ConnectionPresenter>,
  val editProfile: Provider<EditProfilePresenter>,
  val profile: Provider<ProfilePresenter>,
  val userProfile: Provider<UserProfilePresenter>,
  val search: Provider<SearchPresenter>,
  val safety: Provider<io.github.kerynex.android.modules.settings.SafetyPresenter>,
  val accountSecurity: Provider<AccountSecurityPresenter>,
  val blockedUsers: Provider<BlockedUsersPresenter>,
  val devices: Provider<DevicesPresenter>,
  val languageSettings: Provider<LanguageSettingsPresenter>,
  val notificationSettings: Provider<NotificationSettingsPresenter>
)
