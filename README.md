# PocketTape — Native Solana Seeker Pocket Radar, Token Security Scanner & Price Alerts

> Built from scratch for the **Long Tail Hackathon: Seeker Mobile Apps with CoinGecko Data** (`1–15 Dec 2026`).
> Scaffolded from the official **`solana-mobile/templates` (`kotlin-compose-minimal`)** template with **Seeker Connect (Mobile Wallet Adapter 2.0)**.

- **Installable Signed Android APK (GitHub Release):** [Download `PocketTape-v1.0.0.apk`](https://github.com/tunansong06-png/pockettape/releases/latest)
- **Live Zero-Key Edge Proxy & Companion Page:** https://pockettape-api.pages.dev
- **Data Attribution:** Market prices, DEX pool liquidity, 24h flow, and trending Solana pools powered by **[CoinGecko API](https://www.coingecko.com/en/api)**.

## Why PocketTape Belongs on a Phone (Solana Seeker)
1. **Scan Before You Buy (QR / Clipboard / Mint Radar):** Scan a Solana token QR code (`solana:<addr>?spl-token=<mint>`) or paste any Solscan / DexScreener / Jupiter URL for instant CoinGecko liquidity, pool age, and 24h buy/sell ratio combined with live Solana Mainnet RPC `Mint Authority` and `Freeze Authority` verification.
2. **Seeker Connect (MWA 2.0) + Seeker Genesis Token (SGT):** Connects natively to Seed Vault, Phantom Mobile, Solflare Mobile, or Solana Mobile's Fake Wallet via `com.solanamobile:seeker-connect`. Automatically verifies **Seeker Genesis Token (Token-2022)** ownership, displays live CoinGecko-priced wallet holdings, and lets users cryptographically sign timestamped **Risk Attestation Receipts**.
3. **Native Android Price Alerts (`PriceAlertReceiver`):** Set above/below USD price triggers for any Solana token; evaluated locally on-device with real Android system notifications (`NotificationChannel`) and 1-tap deep links straight back into the token scan/trade view.
4. **Native Android Home-Screen Watchlist Widget (`PocketTapeWidgetProvider`):** Pin live CoinGecko SOL / JUP / JTO / USDY prices directly to your Seeker home screen with 1-tap refresh.
5. **Zero API Keys in the APK:** Every CoinGecko and Solana RPC call routes through our lightweight Cloudflare Pages Edge Proxy (`https://pockettape-api.pages.dev/api/...`), so no API key is ever bundled in the APK or committed to git.

## CoinGecko Endpoints Used (via Edge Proxy)
- `GET /networks/solana/trending_pools` — Live trending Solana long-tail pools
- `GET /networks/solana/tokens/multi/{addresses}` — Solana majors & tokenized RWA (`USDY`, `SOL`, `JUP`, `JTO`, `PYTH`, `RAY`, `BONK`)
- `GET /networks/solana/tokens/{address}?include=top_pools` — Deep token price, FDV, top DEX pools, pool age & 24h buy/sell transactions
- `GET /simple/networks/solana/token_price/{addresses}` — Batch pricing for connected Seeker wallet holdings

## Build & Test Locally
```bash
./gradlew testDebugUnitTest
./gradlew assembleRelease
```

## License
MIT
