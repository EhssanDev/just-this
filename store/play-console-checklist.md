# Play Console – what to fill in (Libro, package dev.ehssan.libro)

1. **Create app** → name "Libro – PDF Book Reader", default language English, App (not game), Free.
2. **App content**
   - Privacy policy: the URL from listing.md
   - Ads: **Yes, the app contains ads**
   - App access: all functionality available without login
   - Target audience: **13+** (or 18+), not designed for children
   - Content rating (IARC): category "Utility / Reference"; answer **No** to violence, sexual content, drugs, gambling, user-generated content, location sharing → "Everyone"
   - News app: No · Government app: No · Financial features: No · Health: No
   - **Data safety**: App collects data: **Yes** — only through Google AdMob (follow Google's "Data disclosure for AdMob" page and tick what it lists: Device or other IDs (advertising ID), approximate location (from IP), app interactions, diagnostics). Purpose: Advertising. Shared with Google. Data is encrypted in transit. Users can't request deletion through the app (nothing is stored by us). The app itself does not collect or send your PDFs.
   - Advertising ID declaration: **Yes** (uses advertising ID for advertising)
3. **Store listing**: texts from listing.md, icon `icon-512.png`, feature graphic `feature-graphic-1024x500.png`, 2–8 phone screenshots.
4. **Release**: Production (or Closed testing first) → Create release → upload `app-release.aab` from the Actions artifact "libro-play-aab" → accept Play App Signing.
5. **AdMob**: after the app is live on Play, link it in AdMob (App settings → App store details).
> New personal developer accounts must run a closed test with 12+ testers for 14 days before applying for production. An older account may be exempt.
