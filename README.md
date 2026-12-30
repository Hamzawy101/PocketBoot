# PocketBoot
<img width="1024" height="1024" alt="media_8279e0301b988711f06baaced9af22c9" src="https://github.com/user-attachments/assets/96ff4bbd-cffa-414b-b0ea-0e1260e5ad25" />

**PocketBoot** is an Android app that works as both a **bootable USB flasher** and a **virtual bootable USB/CD-ROM drive** (on rooted devices). Flash Linux, Windows, and recovery images directly from your phone over USB-OTG, discover and download ISOs with checksum verification, or mount an ISO straight over USB to boot a PC.

## Features

### Flash — Bootable USB Creator
- Direct USB-OTG mass storage flashing via Android's USB Host API (no root required)
- Supports raw **`.iso`**, **`.img`**, and compressed **`.gz` / `.xz`** images with live progress tracking (including compressed-byte progress)
- **Etcher-style** raw image flashing and **Rufus-style** bootable USB formatting:
  - FAT32, exFAT, and `ext2` Linux persistence partition creation
  - ISO-9660 / UDF parsing and Windows `install.wim` splitting
  - Optional Windows unattended setup configuration
- Pre-flash checksum calculation (MD5/SHA-1/SHA-256), read-back verification, and resilient USB mass storage retry/recovery handling
- Background foreground-service flashing with wake-lock renewal and live notifications

### Boot — USB Gadget Drive Emulator *(Root Required)*
- Presents your phone to a PC as a bootable **USB Mass Storage** or **CD-ROM** drive via Linux ConfigFS
- **Folder-based ISO Library** scanner for quickly switching mounted images
- Built-in **Mini-OS v2.0** hybrid BIOS/UEFI test image and instant El Torito CD-ROM boot image to verify PC firmware detection
- One-tap unmount & restore to normal USB behavior

### OS Hunter — Discovery & Downloads
- Built-in catalog and mirror sync for Linux, recovery, and Android x86 distributions
- Guided matcher wizard to filter OS choices by use case and hardware
- Queued, resumable background downloads with speed/ETA notifications and automatic SHA-256 verification

### Setup, Diagnostics & Design
- Granular USB, SAF folder, notification, and root permission dashboard
- Shareable diagnostics & logcat report exporter
- Flash history and configurable buffer/sync/verification settings
- **Material 3** with **Material You** dynamic colors, Light/Dark/System themes, and adaptive **Themed Icons** (Android 13+)
- Optional **Liquid Glass** chrome (with refraction on Android 13+ and clean translucent fallback on older versions)
- Adaptive layout supporting phones (navigation bar) and tablets/foldables (navigation rail)

## Requirements
- **Android 7.0+ (API 24)** (`targetSdk 36`)
- **Flashing:** USB-OTG cable/adapter and Android USB Host support (no root required)
- **Virtual USB/CD-ROM Booting:** Rooted device (Magisk, KernelSU, or APatch) with kernel USB Gadget / ConfigFS support
- **Liquid Glass refraction & Themed Icons:** Android 13+ (API 33+)

## Tech Stack
- **Language:** Kotlin
- **UI:** Jetpack Compose, Material 3, Navigation Compose
- **Concurrency:** Kotlin Coroutines & Flow
- **Storage:** Room & DataStore
- **Graphics:** `io.github.kyant0:backdrop` (optional Liquid Glass layer)
