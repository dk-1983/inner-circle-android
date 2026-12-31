package store.v4rs.innercircle

internal enum class Feedback(val color: Int) {
    INFO(0xffadcaff.toInt()),
    SUCCESS(0xff80e7ad.toInt()),
    WARNING(0xffffd180.toInt()),
    ERROR(0xffffabb2.toInt());

    companion object {
        fun category(message: Int) = when (message) {
            R.string.push_socket, R.string.push_poll, R.string.wake_bound, R.string.share_sent, R.string.call_connected, R.string.alerts_on, R.string.password_saved -> SUCCESS
            R.string.wake_remember, R.string.reconnecting, R.string.restricted_hint, R.string.call_channel_hint, R.string.share_restart, R.string.share_login, R.string.share_key, R.string.call_unlock, R.string.call_permission, R.string.fullscreen_hint, R.string.notifications_denied -> WARNING
            R.string.expired, R.string.save_failed, R.string.rate, R.string.approval_required -> WARNING
            R.string.connecting, R.string.wake_direct, R.string.share_read, R.string.share_upload, R.string.share_confirm, R.string.share_loading,
            R.string.call_alert, R.string.video_incoming, R.string.call_connecting, R.string.call_ending,
            R.string.otp_required, R.string.busy, R.string.loading, R.string.password_rules, R.string.alert_hint,
            R.string.empty_calls, R.string.empty_devices, R.string.empty_chats -> INFO
            else -> ERROR
        }

        fun failure(status: Int, setup: Boolean, code: String? = null) = when (status) {
            400 -> R.string.format_error
            401 -> if (setup) R.string.invalid_invitation else R.string.invalid
            409 -> R.string.already_setup
            403 -> when (if (setup) null else code) {
                "auth.otp_required" -> R.string.otp_required
                "auth.otp_invalid" -> R.string.otp_invalid
                else -> R.string.origin_error
            }
            429 -> R.string.rate
            else -> R.string.failed
        }
    }
}
