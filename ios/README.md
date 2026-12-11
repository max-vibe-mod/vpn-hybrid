# VPN Hybrid — iOS

SwiftUI-клиент под бренд **VPN HYBRID**: тот же чёрно-белый стиль и блоки настроек, что на Android. Туннель — `NEPacketTunnelProvider` + будущий `Libbox.xcframework` (как [sing-box-for-apple / SFI](https://github.com/SagerNet/sing-box-for-apple)).

## Важно (коротко)

Бесплатно как моды (Sideloadly / SideStore): **[SIDELOAD.md](SIDELOAD.md)**  
Симулятор: **[SIMULATOR.md](SIMULATOR.md)**

- На GitHub **без сертификатов** собирают только **симулятор** → артефакт `.app.zip`.
- На **настоящий iPhone** без Apple Developer подписать IPA **нельзя** — ни я, ни Actions не выдают ключи Apple.
- VPN-туннель **в симуляторе не работает** (ограничение Apple); UI — работает, кнопка на симе мокает «Подключено».

| Без ничего (GitHub / Simulator) | С Apple Developer + Mac |
| --- | --- |
| `.app.zip` для симулятора | Подписанный IPA / TestFlight |
| UI + настройки | Реальный Packet Tunnel |

## Структура

```
ios/
  VPNHybrid/          # SwiftUI app
  PacketTunnel/       # Network Extension
  Shared/             # Models, Prefs, ConfigBuilder (паритет с Android)
  Frameworks/         # сюда Libbox.xcframework (не в git)
  Tests/              # unit-тесты билдера
  project.yml         # XcodeGen
  ExportOptions.plist # заготовка экспорта IPA
```

Bundle IDs:

- App: `app.vpnhybrid`
- Tunnel: `app.vpnhybrid.tunnel`
- App Group: `group.app.vpnhybrid`

## Smoke-check (Windows)

```powershell
python ios/Scripts/smoke_check.py
```

## Сборка на Mac

1. Установите Xcode 16+, Homebrew, XcodeGen:

```bash
brew install xcodegen
```

2. Соберите Libbox (из исходников sing-box):

```bash
# нужен Go + sagernet/gomobile — см. документацию sing-box
go run ./cmd/internal/build_libbox -target apple
# скопируйте Libbox.xcframework → ios/Frameworks/
```

3. Сгенерируйте проект и откройте:

```bash
cd ios
bash Scripts/generate_project.sh
open VPNHybrid.xcodeproj
```

4. В Xcode для **VPNHybrid** и **PacketTunnel**:

- Signing → ваша Team
- Capabilities: Network Extensions → Packet Tunnel Provider
- App Groups → `group.app.vpnhybrid`
- Добавьте `Frameworks/Libbox.xcframework` в target **PacketTunnel** (Embed & Sign)
- В `PacketTunnelProvider` допишите старт Libbox (как SFI `ExtensionProvider` / `ServiceSetup`)

5. Archive → Distribute / export:

```bash
xcodebuild -scheme VPNHybrid -configuration Release \
  -destination 'generic/platform=iOS' \
  -archivePath build/VPNHybrid.xcarchive archive

xcodebuild -exportArchive \
  -archivePath build/VPNHybrid.xcarchive \
  -exportOptionsPlist ExportOptions.plist \
  -exportPath build/ipa
```

Установка: AltStore / SideStore / Xcode на своём устройстве (свой сертификат).

## CI

Workflow `.github/workflows/ios.yml` на `macos-latest`:

- ставит XcodeGen
- генерирует проект
- `xcodebuild build` с `CODE_SIGNING_ALLOWED=NO` (проверка компиляции UI + Shared + stub extension)

Подписанная IPA в CI — только после Apple secrets (см. ниже).

## Как на GitHub собирают и подписывают IPA

Официально: [Installing an Apple certificate on macOS runners](https://docs.github.com/en/actions/how-tos/deploy/deploy-to-third-party-platforms/sign-xcode-applications).  
Практика VPN/sing-box: [SagerNet/sing-box `build.yml`](https://github.com/SagerNet/sing-box/blob/main/.github/workflows/build.yml) — Mac runner, import `.p12` + profiles, archive, `exportArchive`.

Нужен **macos-*** runner и **платный** Apple Developer. Для VPN Hybrid — **два** App ID и **два** профиля: `app.vpnhybrid` + `app.vpnhybrid.tunnel`, оба с Network Extension + App Group.

### Способ A — ручная подпись (стабильнее на Actions)

Секреты (всё в Base64, кроме паролей):

| Secret | Что это |
| --- | --- |
| `BUILD_CERTIFICATE_BASE64` | Apple Distribution `.p12` |
| `P12_PASSWORD` | пароль к `.p12` |
| `KEYCHAIN_PASSWORD` | любой пароль для временного keychain |
| `BUILD_PROVISION_PROFILE_APP_BASE64` | `.mobileprovision` для app |
| `BUILD_PROVISION_PROFILE_TUNNEL_BASE64` | `.mobileprovision` для PacketTunnel |
| `APPLE_TEAM_ID` | Team ID |

На runner каждый job:

1. Создать keychain → `security import` сертификата → `set-key-partition-list`
2. Положить профили в `~/Library/MobileDevice/Provisioning Profiles/<UUID>.mobileprovision`
3. `xcodebuild archive` (manual signing / profile specifier)
4. `xcodebuild -exportArchive -exportOptionsPlist …` с `method=debugging|ad-hoc|app-store`, `signingStyle=manual`, map bundleId → имя профиля
5. `codesign --verify --deep --strict` по `.app` внутри IPA
6. `actions/upload-artifact` с `.ipa`

Не использовать `-allowProvisioningUpdates` без ASC-ключа: ephemeral runner иначе плодит сертификаты и упирается в лимит Apple.

### Способ B — App Store Connect API key (как современные релизы)

Секреты: `ASC_KEY_P8` (base64 `.p8`), `ASC_KEY_ID`, `ASC_ISSUER_ID`, `APPLE_TEAM_ID`.

```bash
xcodebuild archive … \
  -allowProvisioningUpdates \
  -authenticationKeyPath AuthKey_$ASC_KEY_ID.p8 \
  -authenticationKeyID $ASC_KEY_ID \
  -authenticationKeyIssuerID $ASC_ISSUER_ID \
  DEVELOPMENT_TEAM=$APPLE_TEAM_ID CODE_SIGN_STYLE=Automatic

xcodebuild -exportArchive … \
  -exportOptionsPlist ExportOptions.plist \
  -allowProvisioningUpdates \
  -authenticationKeyPath … -authenticationKeyID … -authenticationKeyIssuerID …

xcrun altool --upload-app -f *.ipa -t ios --apiKey $ASC_KEY_ID --apiIssuer $ASC_ISSUER_ID
```

Так делают TestFlight-пайплайны; SFI/sing-box тоже передают ASC key в `archive` / `exportArchive`.

### Важно для нашего VPN

- Без entitlement Network Extension IPA может собраться, но туннель на устройстве не поднимется.
- Ad-hoc / development IPA ставится через Xcode / AltStore / SideStore на устройства из профиля; App Store IPA — через TestFlight.
- Без ваших секретов GitHub **не** выдаст рабочий IPA — только unsigned compile-check, который уже в репо.

## Паритет с Android

Уже перенесено:

- Тема Ink / Card / Paper, бренд VPN HYBRID
- Вкладки Главная / Серверы / Настройки
- Блоки настроек: Туннель, Обход ТСПУ, Маршрутизация, Экран, Приватность
- Prefs: sniff, DoH, TLS fragment, block QUIC, spyWatch, …
- ConfigBuilder: sniff, hijack-dns, QUIC reject, FakeIP, selector/urltest (без `strict_route` / `exclude_package` — на Apple недоступны)

Ещё на Mac:

- Полный Importer подписок (как Android)
- Реальный старт Libbox в extension
- Пинг / SpeedRank на устройстве
