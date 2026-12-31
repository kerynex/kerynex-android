package io.github.kerynex.android.widgets

import androidx.annotation.StringRes
import io.github.kerynex.android.R
import io.github.kerynex.android.core.BusinessError
import io.github.kerynex.android.core.CoreException

@StringRes
internal fun Throwable.businessErrorResource(): Int? {
  val error = this as? CoreException ?: cause as? CoreException ?: return null
  if (BusinessError.VERIFY_CODE_INVALID == error.business && "1" == error.metadata["attempts_remaining"]) {
    return R.string.business_last_attempt
  }
  return when (error.business) {
    BusinessError.INVALID_TOKEN                 -> R.string.business_invalid_token
    BusinessError.TOKEN_EXPIRED                 -> R.string.business_invalid_token
    BusinessError.REFRESH_TOKEN_INVALID         -> R.string.business_invalid_token
    BusinessError.REFRESH_TOKEN_REUSED          -> R.string.business_invalid_token
    BusinessError.DEVICE_LIMIT_EXCEEDED         -> R.string.business_device_limit_exceeded
    BusinessError.REFRESH_RATE_LIMITED          -> R.string.login_try_later
    BusinessError.INVALID_FRAME                 -> R.string.business_invalid_frame
    BusinessError.CONNECTION_REPLACED           -> R.string.business_connection_replaced
    BusinessError.VERIFY_CODE_RATE_LIMITED      -> R.string.login_try_later
    BusinessError.VERIFY_CODE_DAILY_LIMIT       -> R.string.login_limit_today
    BusinessError.VERIFY_CODE_SEND_FAILED       -> R.string.login_send_failed
    BusinessError.VERIFY_TOKEN_EXPIRED          -> R.string.business_verify_token_expired
    BusinessError.VERIFY_CODE_INVALID           -> R.string.login_verify_failed
    BusinessError.VERIFY_CODE_TOO_MANY_ATTEMPTS -> R.string.business_verify_code_too_many_attempts
    BusinessError.INVALID_PASSWORD              -> R.string.login_password_failed
    BusinessError.ACCOUNT_LOCKED                -> R.string.business_account_locked
    BusinessError.PASSWORD_TOO_WEAK             -> R.string.business_password_too_weak
    BusinessError.RESET_TOKEN_INVALID           -> R.string.business_reset_token_invalid
    BusinessError.PASSWORD_NOT_SET              -> R.string.business_password_not_set
    BusinessError.SAME_PASSWORD                 -> R.string.business_same_password
    BusinessError.PASSWORD_ALREADY_SET          -> R.string.business_password_already_set
    BusinessError.INVALID_EMAIL                 -> R.string.business_invalid_email
    BusinessError.INVALID_PHONE                 -> R.string.business_invalid_phone
    BusinessError.LOGIN_METHOD_NOT_ALLOWED      -> R.string.business_login_method_not_allowed
    BusinessError.USER_NOT_FOUND                -> R.string.business_user_not_found
    BusinessError.USERNAME_TAKEN                -> R.string.business_username_taken
    BusinessError.USERNAME_ALREADY_CHANGED      -> R.string.business_username_already_changed
    BusinessError.INVALID_USERNAME_FORMAT       -> R.string.business_invalid_username_format
    BusinessError.PHONE_ALREADY_BOUND           -> R.string.business_phone_already_bound
    BusinessError.EMAIL_ALREADY_BOUND           -> R.string.business_email_already_bound
    BusinessError.NICKNAME_TOO_LONG             -> R.string.business_nickname_too_long
    BusinessError.SIGNATURE_TOO_LONG            -> R.string.business_signature_too_long
    BusinessError.DEVICE_NOT_FOUND              -> R.string.business_device_not_found
    BusinessError.CANNOT_REMOVE_CURRENT_DEVICE  -> R.string.business_cannot_remove_current_device
    BusinessError.USERNAME_RESERVED             -> R.string.business_username_reserved
    BusinessError.ALREADY_CONTACTS              -> R.string.business_already_contacts
    BusinessError.FRIEND_REQUEST_EXISTS         -> R.string.business_friend_request_exists
    BusinessError.FRIEND_REQUEST_NOT_FOUND      -> R.string.business_friend_request_not_found
    BusinessError.FRIEND_REQUEST_HANDLED        -> R.string.business_friend_request_handled
    BusinessError.CANNOT_ADD_SELF               -> R.string.business_cannot_add_self
    BusinessError.USER_BLOCKED                  -> R.string.business_user_blocked
    BusinessError.NOT_CONTACTS                  -> R.string.business_not_contacts
    BusinessError.ALREADY_BLOCKED               -> R.string.business_already_blocked
    BusinessError.NOT_BLOCKED                   -> R.string.business_not_blocked
    BusinessError.AGENT_PRIVATE                 -> R.string.business_agent_private
    BusinessError.USE_SEND_FRIEND_REQUEST       -> R.string.business_use_send_friend_request
    BusinessError.USE_ADD_CONTACT               -> R.string.business_use_add_contact
    BusinessError.GROUP_NOT_FOUND               -> R.string.business_group_not_found
    BusinessError.GROUP_DISSOLVED               -> R.string.business_group_dissolved
    BusinessError.NOT_GROUP_MEMBER              -> R.string.business_not_group_member
    BusinessError.NOT_GROUP_OWNER               -> R.string.business_not_group_owner
    BusinessError.ALREADY_GROUP_MEMBER          -> R.string.business_already_group_member
    BusinessError.GROUP_MEMBER_LIMIT            -> R.string.business_group_member_limit
    BusinessError.GROUP_AGENT_LIMIT             -> R.string.business_group_agent_limit
    BusinessError.CANNOT_KICK_OWNER             -> R.string.business_cannot_kick_owner
    BusinessError.GROUP_NAME_INVALID            -> R.string.business_group_name_invalid
    BusinessError.USER_GROUP_LIMIT              -> R.string.business_user_group_limit
    BusinessError.INVITE_BLOCKED_USER           -> R.string.business_invite_blocked_user
    BusinessError.OWNER_CANNOT_LEAVE            -> R.string.business_owner_cannot_leave
    BusinessError.GROUP_TOO_FEW_MEMBERS         -> R.string.business_group_too_few_members
    BusinessError.CONVERSATION_NOT_FOUND        -> R.string.business_conversation_not_found
    BusinessError.NOT_CONVERSATION_MEMBER       -> R.string.business_not_conversation_member
    BusinessError.CONVERSATION_READONLY         -> R.string.business_conversation_readonly
    BusinessError.MESSAGE_NOT_FOUND             -> R.string.business_message_not_found
    BusinessError.NOT_MESSAGE_SENDER            -> R.string.business_not_message_sender
    BusinessError.RECALL_TIMEOUT                -> R.string.business_recall_timeout
    BusinessError.MESSAGE_ALREADY_RECALLED      -> R.string.business_message_already_recalled
    BusinessError.INVALID_MESSAGE_TYPE          -> R.string.business_invalid_message_type
    BusinessError.MESSAGE_TOO_LONG              -> R.string.business_message_too_long
    BusinessError.SEND_BLOCKED                  -> R.string.business_send_blocked
    BusinessError.DUPLICATE_MESSAGE             -> R.string.business_duplicate_message
    BusinessError.STREAM_NOT_FOUND              -> R.string.business_stream_not_found
    BusinessError.STREAM_SEQ_INVALID            -> R.string.business_stream_seq_invalid
    BusinessError.CARD_ACTION_EXPIRED           -> R.string.business_card_action_expired
    BusinessError.STREAM_ALREADY_ENDED          -> R.string.business_stream_already_ended
    BusinessError.MESSAGE_TYPE_MISMATCH         -> R.string.business_message_type_mismatch
    BusinessError.NOT_CARD_MESSAGE              -> R.string.business_not_card_message
    BusinessError.INVALID_CARD_CONTENT          -> R.string.business_invalid_card_content
    BusinessError.INVALID_REACTION              -> R.string.business_invalid_reaction
    BusinessError.REACTION_LIMIT                -> R.string.business_reaction_limit
    BusinessError.AGENT_NOT_FOUND               -> R.string.miniapp_agent_not_found
    BusinessError.AGENT_DELETED                 -> R.string.business_agent_deleted
    BusinessError.AGENT_USERNAME_TAKEN          -> R.string.business_agent_username_taken
    BusinessError.NOT_AGENT_CREATOR             -> R.string.business_not_agent_creator
    BusinessError.WEBHOOK_VERIFICATION_FAILED   -> R.string.business_webhook_verification_failed
    BusinessError.WEBHOOK_NOT_CONFIGURED        -> R.string.business_webhook_not_configured
    BusinessError.IP_NOT_ALLOWED                -> R.string.business_ip_not_allowed
    BusinessError.COMMANDS_LIMIT_EXCEEDED       -> R.string.business_commands_limit_exceeded
    BusinessError.AGENTROOT_ALREADY_EXISTS      -> R.string.business_agentroot_already_exists
    BusinessError.INVALID_DELIVERY_CONFIG       -> R.string.business_invalid_delivery_config
    BusinessError.DELIVERY_MODE_MISMATCH        -> R.string.business_delivery_mode_mismatch
    BusinessError.MINI_APP_NOT_ENABLED          -> R.string.business_mini_app_not_enabled
    BusinessError.INVALID_MINI_APP_URL          -> R.string.business_invalid_mini_app_url
    BusinessError.MINI_APP_ACCESS_DENIED        -> R.string.business_mini_app_access_denied
    BusinessError.FILE_TOO_LARGE                -> R.string.business_file_too_large
    BusinessError.UNSUPPORTED_FILE_TYPE         -> R.string.business_unsupported_file_type
    BusinessError.UPLOAD_SESSION_EXPIRED        -> R.string.business_upload_session_expired
    BusinessError.UPLOAD_SESSION_NOT_FOUND      -> R.string.business_upload_session_expired
    BusinessError.FILE_INCOMPLETE               -> R.string.business_file_incomplete
    BusinessError.INVALID_PURPOSE               -> R.string.business_invalid_purpose
    BusinessError.FILE_NOT_FOUND                -> R.string.business_file_not_found
    BusinessError.MEDIA_RATE_LIMITED            -> R.string.business_media_rate_limited
    BusinessError.INVALID_PUSH_TOKEN            -> R.string.business_invalid_push_token
    BusinessError.UNSUPPORTED_PUSH_PLATFORM     -> R.string.business_unsupported_push_platform
    BusinessError.PUSH_TOKEN_NOT_FOUND          -> R.string.business_push_token_not_found
    null                                        -> null
  }
}
