package io.github.kerynex.android.client

import com.api.v1.*

internal class ApiClients(baseURL: String) {
  private val rpc = Rpc(baseURL)
  val safety = rpc
  val tasks = rpc
  val activity = rpc
  val workspace = rpc
  val auth = AuthServiceCalls(rpc)
  val conversations = ConversationServiceCalls(rpc)
  val messages = MessageServiceCalls(rpc)
  val contacts = ContactServiceCalls(rpc)
  val groups = GroupServiceCalls(rpc)
  val media = MediaServiceCalls(rpc)
  val agents = AgentServiceCalls(rpc)
  val users = UserServiceCalls(rpc)
  val push = PushServiceCalls(rpc)
  val sync = SyncServiceCalls(rpc)
}

internal class AuthServiceCalls(private val rpc: Rpc) {
  suspend fun requestVerifyCode(request: RequestVerifyCodeRequest, headers: Headers) =
    rpc.send("/api.v1.AuthService/RequestVerifyCode", request, headers, RequestVerifyCodeResponse.parser())

  suspend fun verifyCode(request: VerifyCodeRequest, headers: Headers) =
    rpc.send("/api.v1.AuthService/VerifyCode", request, headers, VerifyCodeResponse.parser())

  suspend fun loginPassword(request: LoginPasswordRequest, headers: Headers) =
    rpc.send("/api.v1.AuthService/LoginPassword", request, headers, LoginPasswordResponse.parser())

  suspend fun refreshToken(request: RefreshTokenRequest, headers: Headers) =
    rpc.send("/api.v1.AuthService/RefreshToken", request, headers, RefreshTokenResponse.parser())

  suspend fun logout(request: LogoutRequest, headers: Headers) =
    rpc.send("/api.v1.AuthService/Logout", request, headers, LogoutResponse.parser())

  suspend fun logoutAll(request: LogoutAllRequest, headers: Headers) =
    rpc.send("/api.v1.AuthService/LogoutAll", request, headers, LogoutAllResponse.parser())

  suspend fun setupPassword(request: SetupPasswordRequest, headers: Headers) =
    rpc.send("/api.v1.AuthService/SetupPassword", request, headers, SetupPasswordResponse.parser())

  suspend fun changePassword(request: ChangePasswordRequest, headers: Headers) =
    rpc.send("/api.v1.AuthService/ChangePassword", request, headers, ChangePasswordResponse.parser())

  suspend fun resetPasswordRequest(request: ResetPasswordRequestRequest, headers: Headers) =
    rpc.send("/api.v1.AuthService/ResetPasswordRequest", request, headers, ResetPasswordRequestResponse.parser())

  suspend fun resetPasswordVerify(request: ResetPasswordVerifyRequest, headers: Headers) =
    rpc.send("/api.v1.AuthService/ResetPasswordVerify", request, headers, ResetPasswordVerifyResponse.parser())

  suspend fun resetPasswordConfirm(request: ResetPasswordConfirmRequest, headers: Headers) =
    rpc.send("/api.v1.AuthService/ResetPasswordConfirm", request, headers, ResetPasswordConfirmResponse.parser())

  suspend fun getClientConfig(request: GetClientConfigRequest, headers: Headers) =
    rpc.send("/api.v1.AuthService/GetClientConfig", request, headers, GetClientConfigResponse.parser())
}

internal class ConversationServiceCalls(private val rpc: Rpc) {
  suspend fun getConversation(request: GetConversationRequest, headers: Headers) =
    rpc.send("/api.v1.ConversationService/GetConversation", request, headers, GetConversationResponse.parser())

  suspend fun listConversations(request: ListConversationsRequest, headers: Headers) =
    rpc.send("/api.v1.ConversationService/ListConversations", request, headers, ListConversationsResponse.parser())

  suspend fun updateConversationAction(request: UpdateConversationActionRequest, headers: Headers) =
    rpc.send("/api.v1.ConversationService/UpdateConversationAction", request, headers, UpdateConversationActionResponse.parser())

  suspend fun markAsRead(request: MarkAsReadRequest, headers: Headers) =
    rpc.send("/api.v1.ConversationService/MarkAsRead", request, headers, MarkAsReadResponse.parser())
}

internal class MessageServiceCalls(private val rpc: Rpc) {
  suspend fun setMessageReaction(request: SetMessageReactionRequest, headers: Headers) =
    rpc.send("/api.v1.MessageService/SetMessageReaction", request, headers, SetMessageReactionResponse.parser())

  suspend fun removeMessageReaction(request: RemoveMessageReactionRequest, headers: Headers) =
    rpc.send("/api.v1.MessageService/RemoveMessageReaction", request, headers, RemoveMessageReactionResponse.parser())

  suspend fun listMessageReactors(request: ListMessageReactorsRequest, headers: Headers) =
    rpc.send("/api.v1.MessageService/ListMessageReactors", request, headers, ListMessageReactorsResponse.parser())

  suspend fun sendMessage(request: SendMessageRequest, headers: Headers) =
    rpc.send("/api.v1.MessageService/SendMessage", request, headers, SendMessageResponse.parser())

  suspend fun editMessage(request: EditMessageRequest, headers: Headers) =
    rpc.send("/api.v1.MessageService/EditMessage", request, headers, EditMessageResponse.parser())

  suspend fun deleteMessages(request: DeleteMessagesRequest, headers: Headers) =
    rpc.send("/api.v1.MessageService/DeleteMessages", request, headers, DeleteMessagesResponse.parser())

  suspend fun deleteHistory(request: DeleteHistoryRequest, headers: Headers) =
    rpc.send("/api.v1.MessageService/DeleteHistory", request, headers, DeleteHistoryResponse.parser())

  suspend fun recallMessage(request: RecallMessageRequest, headers: Headers) =
    rpc.send("/api.v1.MessageService/RecallMessage", request, headers, RecallMessageResponse.parser())

  suspend fun getMessage(request: GetMessageRequest, headers: Headers) =
    rpc.send("/api.v1.MessageService/GetMessage", request, headers, GetMessageResponse.parser())

  suspend fun getThreadHistory(request: GetThreadHistoryRequest, headers: Headers) =
    rpc.send("/api.v1.MessageService/GetThreadHistory", request, headers, GetThreadHistoryResponse.parser())

  suspend fun getMessageHistory(request: GetMessageHistoryRequest, headers: Headers) =
    rpc.send("/api.v1.MessageService/GetMessageHistory", request, headers, GetMessageHistoryResponse.parser())

  suspend fun submitCardAction(request: SubmitCardActionRequest, headers: Headers) =
    rpc.send("/api.v1.MessageService/SubmitCardAction", request, headers, SubmitCardActionResponse.parser())

  suspend fun pushStreamDelta(request: PushStreamDeltaRequest, headers: Headers) =
    rpc.send("/api.v1.MessageService/PushStreamDelta", request, headers, PushStreamDeltaResponse.parser())

  suspend fun endStream(request: EndStreamRequest, headers: Headers) =
    rpc.send("/api.v1.MessageService/EndStream", request, headers, EndStreamResponse.parser())

  suspend fun errorStream(request: ErrorStreamRequest, headers: Headers) =
    rpc.send("/api.v1.MessageService/ErrorStream", request, headers, ErrorStreamResponse.parser())

  suspend fun answerCardAction(request: AnswerCardActionRequest, headers: Headers) =
    rpc.send("/api.v1.MessageService/AnswerCardAction", request, headers, AnswerCardActionResponse.parser())
}

internal class ContactServiceCalls(private val rpc: Rpc) {
  suspend fun sendFriendRequest(request: SendFriendRequestRequest, headers: Headers) =
    rpc.send("/api.v1.ContactService/SendFriendRequest", request, headers, SendFriendRequestResponse.parser())

  suspend fun listPendingRequests(request: ListPendingRequestsRequest, headers: Headers) =
    rpc.send("/api.v1.ContactService/ListPendingRequests", request, headers, ListPendingRequestsResponse.parser())

  suspend fun acceptFriendRequest(request: AcceptFriendRequestRequest, headers: Headers) =
    rpc.send("/api.v1.ContactService/AcceptFriendRequest", request, headers, AcceptFriendRequestResponse.parser())

  suspend fun rejectFriendRequest(request: RejectFriendRequestRequest, headers: Headers) =
    rpc.send("/api.v1.ContactService/RejectFriendRequest", request, headers, RejectFriendRequestResponse.parser())

  suspend fun addContact(request: AddContactRequest, headers: Headers) =
    rpc.send("/api.v1.ContactService/AddContact", request, headers, AddContactResponse.parser())

  suspend fun listContacts(request: ListContactsRequest, headers: Headers) =
    rpc.send("/api.v1.ContactService/ListContacts", request, headers, ListContactsResponse.parser())

  suspend fun deleteContact(request: DeleteContactRequest, headers: Headers) =
    rpc.send("/api.v1.ContactService/DeleteContact", request, headers, DeleteContactResponse.parser())

  suspend fun updateContactAlias(request: UpdateContactAliasRequest, headers: Headers) =
    rpc.send("/api.v1.ContactService/UpdateContactAlias", request, headers, UpdateContactAliasResponse.parser())

  suspend fun searchUsers(request: SearchUsersRequest, headers: Headers) =
    rpc.send("/api.v1.ContactService/SearchUsers", request, headers, SearchUsersResponse.parser())

  suspend fun blockUser(request: BlockUserRequest, headers: Headers) =
    rpc.send("/api.v1.ContactService/BlockUser", request, headers, BlockUserResponse.parser())

  suspend fun unblockUser(request: UnblockUserRequest, headers: Headers) =
    rpc.send("/api.v1.ContactService/UnblockUser", request, headers, UnblockUserResponse.parser())

  suspend fun listBlocked(request: ListBlockedRequest, headers: Headers) =
    rpc.send("/api.v1.ContactService/ListBlocked", request, headers, ListBlockedResponse.parser())
}

internal class GroupServiceCalls(private val rpc: Rpc) {
  suspend fun setGroupAdmin(request: SetGroupAdminRequest, headers: Headers) =
    rpc.send("/api.v1.GroupService/SetGroupAdmin", request, headers, SetGroupAdminResponse.parser())

  suspend fun groupInvite(request: GroupInviteRequest, headers: Headers) =
    rpc.send("/api.v1.GroupService/GroupInvite", request, headers, GroupInviteResponse.parser())

  suspend fun joinByInvite(request: JoinByInviteRequest, headers: Headers) =
    rpc.send("/api.v1.GroupService/JoinByInvite", request, headers, JoinByInviteResponse.parser())

  suspend fun createGroup(request: CreateGroupRequest, headers: Headers) =
    rpc.send("/api.v1.GroupService/CreateGroup", request, headers, CreateGroupResponse.parser())

  suspend fun dissolveGroup(request: DissolveGroupRequest, headers: Headers) =
    rpc.send("/api.v1.GroupService/DissolveGroup", request, headers, DissolveGroupResponse.parser())

  suspend fun updateGroupName(request: UpdateGroupNameRequest, headers: Headers) =
    rpc.send("/api.v1.GroupService/UpdateGroupName", request, headers, UpdateGroupNameResponse.parser())

  suspend fun updateGroupAvatar(request: UpdateGroupAvatarRequest, headers: Headers) =
    rpc.send("/api.v1.GroupService/UpdateGroupAvatar", request, headers, UpdateGroupAvatarResponse.parser())

  suspend fun updateGroupDescription(request: UpdateGroupDescriptionRequest, headers: Headers) =
    rpc.send("/api.v1.GroupService/UpdateGroupDescription", request, headers, UpdateGroupDescriptionResponse.parser())

  suspend fun inviteMembers(request: InviteMembersRequest, headers: Headers) =
    rpc.send("/api.v1.GroupService/InviteMembers", request, headers, InviteMembersResponse.parser())

  suspend fun removeMember(request: RemoveMemberRequest, headers: Headers) =
    rpc.send("/api.v1.GroupService/RemoveMember", request, headers, RemoveMemberResponse.parser())

  suspend fun leaveGroup(request: LeaveGroupRequest, headers: Headers) =
    rpc.send("/api.v1.GroupService/LeaveGroup", request, headers, LeaveGroupResponse.parser())

  suspend fun getGroupInfo(request: GetGroupInfoRequest, headers: Headers) =
    rpc.send("/api.v1.GroupService/GetGroupInfo", request, headers, GetGroupInfoResponse.parser())

  suspend fun listGroups(request: ListGroupsRequest, headers: Headers) =
    rpc.send("/api.v1.GroupService/ListGroups", request, headers, ListGroupsResponse.parser())
}

internal class MediaServiceCalls(private val rpc: Rpc) {
  suspend fun prepareUpload(request: PrepareUploadRequest, headers: Headers) =
    rpc.send("/api.v1.MediaService/PrepareUpload", request, headers, PrepareUploadResponse.parser())

  suspend fun completeUpload(request: CompleteUploadRequest, headers: Headers) =
    rpc.send("/api.v1.MediaService/CompleteUpload", request, headers, CompleteUploadResponse.parser())

  suspend fun getDownloadURL(request: GetDownloadURLRequest, headers: Headers) =
    rpc.send("/api.v1.MediaService/GetDownloadURL", request, headers, GetDownloadURLResponse.parser())
}

internal class AgentServiceCalls(private val rpc: Rpc) {
  suspend fun listFeaturedAgents(request: ListFeaturedAgentsRequest, headers: Headers) =
    rpc.send("/api.v1.AgentService/ListFeaturedAgents", request, headers, ListFeaturedAgentsResponse.parser())

  suspend fun getAgentInfo(request: GetAgentInfoRequest, headers: Headers) =
    rpc.send("/api.v1.AgentService/GetAgentInfo", request, headers, GetAgentInfoResponse.parser())

  suspend fun getMiniAppLaunchData(request: GetMiniAppLaunchDataRequest, headers: Headers) =
    rpc.send("/api.v1.AgentService/GetMiniAppLaunchData", request, headers, GetMiniAppLaunchDataResponse.parser())

  suspend fun createAgent(request: CreateAgentRequest, headers: Headers) =
    rpc.send("/api.v1.AgentService/CreateAgent", request, headers, CreateAgentResponse.parser())

  suspend fun listMyAgents(request: ListMyAgentsRequest, headers: Headers) =
    rpc.send("/api.v1.AgentService/ListMyAgents", request, headers, ListMyAgentsResponse.parser())

  suspend fun getMyAgent(request: GetMyAgentRequest, headers: Headers) =
    rpc.send("/api.v1.AgentService/GetMyAgent", request, headers, GetMyAgentResponse.parser())

  suspend fun setAgentConfig(request: SetAgentConfigRequest, headers: Headers) =
    rpc.send("/api.v1.AgentService/SetAgentConfig", request, headers, SetAgentConfigResponse.parser())

  suspend fun deleteMyAgent(request: DeleteMyAgentRequest, headers: Headers) =
    rpc.send("/api.v1.AgentService/DeleteMyAgent", request, headers, DeleteMyAgentResponse.parser())

  suspend fun regenerateAgentToken(request: RegenerateAgentTokenRequest, headers: Headers) =
    rpc.send("/api.v1.AgentService/RegenerateAgentToken", request, headers, RegenerateAgentTokenResponse.parser())

  suspend fun regenerateAgentSecretKey(request: RegenerateAgentSecretKeyRequest, headers: Headers) =
    rpc.send("/api.v1.AgentService/RegenerateAgentSecretKey", request, headers, RegenerateAgentSecretKeyResponse.parser())

  suspend fun setAgentMiniApp(request: SetAgentMiniAppRequest, headers: Headers) =
    rpc.send("/api.v1.AgentService/SetAgentMiniApp", request, headers, SetAgentMiniAppResponse.parser())

  suspend fun updateAgentSelfConfig(request: UpdateAgentSelfConfigRequest, headers: Headers) =
    rpc.send("/api.v1.AgentService/UpdateAgentSelfConfig", request, headers, UpdateAgentSelfConfigResponse.parser())
}

internal class UserServiceCalls(private val rpc: Rpc) {
  suspend fun getProfile(request: GetProfileRequest, headers: Headers) =
    rpc.send("/api.v1.UserService/GetProfile", request, headers, GetProfileResponse.parser())

  suspend fun updateProfile(request: UpdateProfileRequest, headers: Headers) =
    rpc.send("/api.v1.UserService/UpdateProfile", request, headers, UpdateProfileResponse.parser())

  suspend fun listDevices(request: ListDevicesRequest, headers: Headers) =
    rpc.send("/api.v1.UserService/ListDevices", request, headers, ListDevicesResponse.parser())

  suspend fun removeDevice(request: RemoveDeviceRequest, headers: Headers) =
    rpc.send("/api.v1.UserService/RemoveDevice", request, headers, RemoveDeviceResponse.parser())

  suspend fun setUsername(request: SetUsernameRequest, headers: Headers) =
    rpc.send("/api.v1.UserService/SetUsername", request, headers, SetUsernameResponse.parser())

  suspend fun resolveUsername(request: ResolveUsernameRequest, headers: Headers) =
    rpc.send("/api.v1.UserService/ResolveUsername", request, headers, ResolveUsernameResponse.parser())

  suspend fun batchGetUserInfo(request: BatchGetUserInfoRequest, headers: Headers) =
    rpc.send("/api.v1.UserService/BatchGetUserInfo", request, headers, BatchGetUserInfoResponse.parser())
}

internal class PushServiceCalls(private val rpc: Rpc) {
  suspend fun registerToken(request: RegisterTokenRequest, headers: Headers) =
    rpc.send("/api.v1.PushService/RegisterToken", request, headers, RegisterTokenResponse.parser())

  suspend fun unregisterToken(request: UnregisterTokenRequest, headers: Headers) =
    rpc.send("/api.v1.PushService/UnregisterToken", request, headers, UnregisterTokenResponse.parser())
}

internal class SyncServiceCalls(private val rpc: Rpc) {
  suspend fun getDifference(request: GetDifferenceRequest, headers: Headers) =
    rpc.send("/api.v1.SyncService/GetDifference", request, headers, GetDifferenceResponse.parser())

  suspend fun getCurrentState(request: GetCurrentStateRequest, headers: Headers) =
    rpc.send("/api.v1.SyncService/GetCurrentState", request, headers, GetCurrentStateResponse.parser())
}
