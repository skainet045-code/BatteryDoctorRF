# Android source bootstrap

A minimal Kotlin + Jetpack Compose application baseline for Доктор АКБ и Зарядки.
- minSdk 26
- Four navigation sections: Charging, Battery Health, Control, History
- Reads battery percentage, temperature and charging status from ACTION_BATTERY_CHANGED
- Does not claim USB input power measurement or battery-health accuracy without hardware data

This is a bootstrap baseline, not yet the complete feature set (foreground monitoring, Glance widget, persistent session history, RuStore signing and advanced battery estimation remain to be implemented).
