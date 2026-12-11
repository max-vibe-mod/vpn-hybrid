# Простыми словами

## Что люди делают на GitHub «без ничего»

Собирают приложение **для симулятора iPhone** на бесплатном Mac-раннере GitHub:

```text
xcodebuild … -sdk iphonesimulator CODE_SIGNING_ALLOWED=NO
```

Сертификаты Apple **не нужны**. На выходе не IPA для телефона, а файл **`.app.zip`** — его открывают только в Simulator на Mac.

Так делают open-source VPN/приложения: CB-Pro-Proxy, PhoneMonitor, Expo-проекты и т.д.

## Чего я не могу «подписать сам»

Подпись для **настоящего iPhone** выдаёт только Apple (платный Developer).  
Я не могу создать за тебя `.p12` / профиль — их нет «из воздуха», даже на GitHub.

Без этого:

| Что | Можно? |
| --- | --- |
| Сборка UI на симуляторе | Да, без сертификатов |
| Скачать `.app.zip` из Actions | Да |
| Рабочий VPN на симуляторе | Нет (Apple не даёт Packet Tunnel в Simulator) |
| IPA на свой iPhone | Только со своим Apple Developer |

## Что сделано у нас

Workflow [`.github/workflows/ios.yml`](../.github/workflows/ios.yml):

1. Smoke-check структуры
2. Сборка Simulator без подписи
3. Артефакт `VPNHybrid-simulator` (`.app.zip` + README)
4. На симуляторе кнопка «Подключить» **имитирует** статус (мок), чтобы UI тестировать

Когда появится Mac + Apple Developer — тогда уже настоящая подпись и IPA (см. README).
