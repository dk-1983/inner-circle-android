package store.v4rs.innercircle

internal enum class Feedback(val color: Int) {
    INFO(0xffadcaff.toInt()),
    SUCCESS(0xff80e7ad.toInt()),
    WARNING(0xffffd180.toInt()),
    ERROR(0xffffabb2.toInt());

    companion object {
        fun category(message: Int) = when (message) {
            R.string.alerts_on, R.string.password_saved -> SUCCESS
            R.string.notifications_denied -> WARNING
            R.string.expired, R.string.save_failed, R.string.rate, R.string.approval_required -> WARNING
            R.string.busy, R.string.loading, R.string.password_rules, R.string.alert_hint,
            R.string.empty_calls, R.string.empty_devices, R.string.empty_chats -> INFO
            else -> ERROR
        }

        fun failure(status: Int, setup: Boolean) = when (status) {
            400 -> R.string.format_error
            401 -> if (setup) R.string.invalid_invitation else R.string.invalid
            409 -> R.string.already_setup
            403 -> R.string.origin_error
            429 -> R.string.rate
            else -> R.string.failed
        }
    }
}
