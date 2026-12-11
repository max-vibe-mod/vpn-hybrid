import SwiftUI

struct SettingsView: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Text("Настройки")
                    .font(.system(size: 28, weight: .medium))
                    .foregroundStyle(Color.white)
                    .padding(.top, 14)
                Text("sing-box · XHTTP · Packet Tunnel")
                    .font(.system(size: 13))
                    .foregroundStyle(HybridTheme.mute)
                    .padding(.top, 6)
                    .padding(.bottom, 16)

                SettingsBlock(title: "Туннель", caption: "Стабильность связи и фон") {
                    ToggleRow(title: "Плавный переход сети", subtitle: "Wi‑Fi пропал — туннель уходит на мобильный", isOn: $model.smooth) { _ in model.persistPrefs() }
                    SettingsDivider()
                    ToggleRow(title: "Само поднимать туннель", subtitle: "Сервер замолчал — подключение повторяется само", isOn: $model.retry) { _ in model.persistPrefs() }
                    SettingsDivider()
                    ToggleRow(title: "Держать устройство активным", subtitle: "Реже засыпает в фоне (iOS ограничивает)", isOn: $model.awake) { _ in model.persistPrefs() }
                }

                SettingsBlock(title: "Обход ТСПУ", caption: "DNS, sniff и протоколы") {
                    ToggleRow(title: "Определять протокол (sniff)", subtitle: "Нужно для маршрутизации по доменам", isOn: $model.sniff) { _ in model.persistPrefs() }
                    SettingsDivider()
                    ToggleRow(title: "DNS через VPN (DoH)", subtitle: "Запросы DNS идут через туннель", isOn: $model.remoteDns) { _ in model.persistPrefs() }
                    SettingsDivider()
                    ToggleRow(title: "Дробить TLS-записи", subtitle: "Против DPI на VLESS/Reality. На Hysteria не действует", isOn: $model.tlsFrag) { _ in model.persistPrefs() }
                    SettingsDivider()
                    ToggleRow(title: "Блокировать QUIC", subtitle: "YouTube и сайты уходят на TCP — стабильнее через VPN", isOn: $model.blockQuic) { _ in model.persistPrefs() }
                }

                SettingsBlock(title: "Маршрутизация", caption: "Что идёт через туннель") {
                    ToggleRow(title: "Локальная сеть напрямую", subtitle: "Роутер и принтер не через VPN", isOn: $model.lan) { _ in model.persistPrefs() }
                    SettingsDivider()
                    ToggleRow(title: "Без VPN сети нет", subtitle: "On Demand / Always-on на стороне системы", isOn: $model.hold) { _ in model.persistPrefs() }
                }

                SettingsBlock(title: "Экран", caption: "Уведомление и список серверов") {
                    ToggleRow(title: "Скорость в уведомлении", subtitle: "Показывать трафик в статусе (когда доступно)", isOn: $model.noticeSpeed) { _ in model.persistPrefs() }
                    SettingsDivider()
                    VStack(alignment: .leading, spacing: 10) {
                        Text("Отображение пинга")
                            .font(.system(size: 15))
                            .foregroundStyle(Color.white)
                        Text("Как показывать задержку у серверов")
                            .font(.system(size: 12))
                            .foregroundStyle(HybridTheme.mute)
                        HStack(spacing: 8) {
                            Chip(label: "Точка и мс", selected: model.pingShow == "both") {
                                model.pingShow = "both"
                                model.persistPrefs()
                            }
                            Chip(label: "Только мс", selected: model.pingShow == "digits") {
                                model.pingShow = "digits"
                                model.persistPrefs()
                            }
                            Chip(label: "Только точка", selected: model.pingShow == "dot") {
                                model.pingShow = "dot"
                                model.persistPrefs()
                            }
                        }
                    }
                    .padding(.vertical, 8)
                }

                SettingsBlock(title: "Приватность", caption: "Скрытность и проверки VPN") {
                    ToggleRow(title: "Ловить проверки VPN", subtitle: "Предупреждение при IP-probe доменах", isOn: $model.spyWatch) { _ in model.persistPrefs() }
                    SettingsDivider()
                    ToggleRow(title: "Закрыть экран", subtitle: "Подписка не попадает на скриншот", isOn: $model.secure) { _ in model.persistPrefs() }
                }

                DiagnosticsView()
                    .padding(.top, 4)

                Text("Потолок free: ios/SIDELOAD.md · Sideloadly / SideStore / TrollStore")
                    .font(.system(size: 12))
                    .foregroundStyle(HybridTheme.mute)
                    .padding(.top, 8)
                    .padding(.bottom, 28)
            }
            .padding(.horizontal, 18)
        }
    }
}
