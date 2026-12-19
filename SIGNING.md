# Цифровые подписи APK

Все перечисленные оригинальные APK прошли проверку apksigner.
Подтверждены схемы подписи APK v2 и v3.

| Версия | SHA-256 сертификата |
|---|---|
| 1.0 | `0485ca82aba17f49732d45edcfc19492d55e395cd507f9bdd4a593e5edf594e6` |
| 1.1 | `0485ca82aba17f49732d45edcfc19492d55e395cd507f9bdd4a593e5edf594e6` |
| 1.2 | `b73acb3165ed2a4fddb1fcc0241933ccda1a4b4e3d9c2ac181d38e00d3a9168e` |
| 1.2.1 | `b73acb3165ed2a4fddb1fcc0241933ccda1a4b4e3d9c2ac181d38e00d3a9168e` |
| 1.3 | `b73acb3165ed2a4fddb1fcc0241933ccda1a4b4e3d9c2ac181d38e00d3a9168e` |
| 1.3.1 | `3a3831e17559570267f83f5fa1421c547554acf49271da62016ae01a3fb47c4a` |
| 1.3.2 | `3a3831e17559570267f83f5fa1421c547554acf49271da62016ae01a3fb47c4a` |

## Проверка APK

```bash
sha256sum -c SHA256SUMS
apksigner verify --verbose --print-certs <APK>
```

Для проверки всех контрольных сумм поместите
все перечисленные APK рядом с SHA256SUMS.

Приватные ключи подписи не публикуются.
