package store.v4rs.innercircle

internal fun canOpenAlerts(origin: String, url: String, mainFrame: Boolean, gesture: Boolean) =
    mainFrame && gesture && url == "$origin/?notifications=native"
