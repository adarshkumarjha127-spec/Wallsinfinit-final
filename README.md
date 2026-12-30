<div align="center">

# 🌌 Walls Infinit

**A liquid-glass live wallpaper engine for Android built with Jetpack Compose, OpenGL ES, and a battery-aware WallpaperService.**

![Android](https://img.shields.io/badge/Android-7.0%2B%20(API%2024)-3DDC84?style=for-the-badge&logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)
![OpenGL ES](https://img.shields.io/badge/OpenGL%20ES-2.0-5586A4?style=for-the-badge&logo=opengl&logoColor=white)
![Version](https://img.shields.io/badge/Version-1.0-0A84FF?style=for-the-badge)

</div>

---

## ✨ Highlights

- **Independent Home & Lock Screen Effects** — Run different motion styles, brightness levels, and entrance zoom on your Lock Screen and Home Screen.
- **Liquid-Glass & Haze UI** — Frosted glass surfaces with custom refraction highlights, spring-press physics, and tactile audio/haptic feedback.
- **Interactive Experience Preview** — Test wallpapers and live effects inside a simulated 2-page Home & Lock Screen phone frame before applying.
- **Smart Multi-Wallpaper Rotation** — Select up to **5 wallpapers** and rotate automatically every `1h`, `5h`, `12h`, `24h`, `On unlock`, or manually.
- **Battery Guardian & FPS Control** — Pause motion effects automatically below your chosen battery percentage and tune Target FPS (`30 / 60 / 90`), Effect Speed, and Effect Density.
- **4K-Safe Resolution Scaling** — Automatically scales oversized images to match your display budget while keeping lightweight `RGB_565` gallery thumbnails.
- **Wall Infinit Clock Widget** — Minimalist home-screen clock widget displaying the active wallpaper title.

---

## 🎨 Motion Effects

| Effect | Description |
| :--- | :--- |
| **Kinetic** | Smooth parallax motion tied to launcher page scrolling |
| **Serene Sakura** | Drifting cherry blossom petals with adjustable tempo |
| **Silent Rain** | OpenGL ES frosted-glass condensation & refractive water droplets |
| **Autumn Waltz** | Layered drifting leaves with gentle breeze physics |
| **Pulse** | Subtle breathing ambient glow surge |
| **Behind the Glass** | Atmospheric frosted silhouettes and contact haze |
| **Static** | Crisp, motionless wallpaper display |

---

## 🖼️ Built-In Collection & Custom Import

Includes **9 built-in wallpapers** (*Cosmic Flow, Peaceful Forest, Abstract Fluid, Nova Wave, Metro Dusk, Forest Floor, Peak, Canyon, Desert Dune*) plus zero-permission custom image import via the **Android Photo Picker**.

---

## 📥 Download & Install

1. Go to [**Releases**](../../releases) and download **`Walls-Infinit-v1.0.apk`**.
2. Install it on your Android device (**Android 7.0 / API 24+**).
3. Open **Walls Infinit**, select 1–5 wallpapers, customize your Home & Lock effects, and tap **Set as Live Wallpaper**.

---

## 🛠️ Tech Stack

- **Language & UI:** Kotlin, Jetpack Compose, Material 3
- **Blur & Glass:** [Haze](https://github.com/chrisbanes/haze) + custom liquid-glass lens modifiers
- **Live Rendering:** Android `WallpaperService` (Canvas & OpenGL ES 2.0)
- **Persistence & Concurrency:** Room Database, Kotlin Coroutines & Flow, ViewModel

---

## 🏗️ Build from Source

```bash
git clone https://github.com/<adarshkumarjha127-spec>/<Wallsinfinit-final>.git
cd <Wallsinfinit-final>
./gradlew assembleDebug
