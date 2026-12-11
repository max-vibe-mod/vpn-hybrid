# Потолок бесплатного пути (как моды)

Это максимум без оплаты Apple Developer — та же схема, что у sideload-модов на GitHub.

## Цепочка

```text
GitHub Actions (бесплатно на public)
  → IPA без сертификатов Apple
  → ldid на app + PacketTunnel (как TrollStore-моды)
  → артефакт / Release

Ты:
  Sideloadly (Windows) или SideStore/AltStore
  → свой бесплатный Apple ID
  → установка на iPhone (7 дней, потом Refresh)
```

Никакого $99 в CI. Подпись делает **твой** Apple ID (или TrollStore).

## Как получить IPA

1. Запушь репо на GitHub.
2. **Actions → «iOS IPA sideload (free ceiling)» → Run workflow**.
3. Скачай `VPNHybrid-sideload-ipa`:
   - `VPNHybrid-sideload.ipa` — Sideloadly / SideStore / AltStore
   - `VPNHybrid-trollstore.ipa` — тот же билд под TrollStore
   - `vpnhybrid-altstore.json` — source (после тега `ios-v*` URL на Release)

Тег `ios-v1.0.0` → Release с IPA автоматически.

## Установка (потолок free)

### A. Sideloadly (Windows, проще всего)

1. [sideloadly.io](https://sideloadly.io) + iPhone по USB  
2. Свой **бесплатный** Apple ID  
3. IPA → Start  
4. **Не включай** Remove Extensions / Remove PlugIns  

Refresh раз в ~7 дней.

### B. SideStore / AltStore

Sources → добавить `vpnhybrid-altstore.json` (из Release) или поставить IPA вручную через +.

### C. TrollStore (если iOS позволяет)

Ставь `VPNHybrid-trollstore.ipa` — без 7-дневного лимита. Это реальный потолок free для VPN-модов.

## Что реально получишь

| | Free Apple ID + Sideloadly | TrollStore | Paid Developer |
| --- | --- | --- | --- |
| Поставить приложение | да | да | да |
| UI / настройки / конфиг | да | да | да |
| Системный Packet Tunnel | часто **нет** | часто **да*** | да |

\* если iOS + TrollStore принимают ldid entitlements с `packet-tunnel-provider`.

На главной экране блок **ПОТОЛОК FREE** показывает, есть ли PlugIns в бандле и что делать.

## Не ломай потолок

- Не удаляй `PlugIns/PacketTunnel.appex` при установке  
- Не меняй bundle id в Sideloadly так, чтобы extension отвалился  
- Public repo = безлимит минут Actions для этой сборки  
