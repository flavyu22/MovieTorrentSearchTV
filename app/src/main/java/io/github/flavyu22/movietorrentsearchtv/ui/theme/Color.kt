package io.github.flavyu22.movietorrentsearchtv.ui.theme

import androidx.compose.ui.graphics.Color

// Paleta de culori Ultra Pro (inspirata de Netflix)
val AlmostBlack = Color(0xFF0F1014) // Fundal principal (negru rece, mai puțin „plat")
val NetflixRed = Color(0xFFE50914)  // Accent principal, butoane importante
val Grey = Color(0xFFA9AEB8)        // Text secundar, hint-uri
val White = Color.White              // Text principal, iconite

// Culori pentru starea de focus
val FocusWhite = Color.White         // Fundalul elementului selectat
val FocusBlack = Color.Black         // Textul elementului selectat
val FocusBorder = Color(0f, 0f, 0f, 0.4f) // Umbra subtila in jurul selectiei
val SoftBlue = Color(0xFF4C9AFF)     // Accent secundar pentru focus/labels

// ─── Suprafețe (straturi de elevație pe fundalul AlmostBlack) ─────────────────
val Surface1 = Color(0xFF17191F)     // Carduri / rânduri în repaus
val Surface2 = Color(0xFF23262E)     // Element focalizat / panouri ridicate
val Outline = Color(0x14FFFFFF)      // Contur fin (8% alb)
val TextPrimary = Color(0xFFF2F3F5)  // Titluri
val TextMuted = Color(0xFF7C828D)    // Metadate de rang 3

// ─── Semantice ────────────────────────────────────────────────────────────────
val RatingGold = Color(0xFFF5C518)   // Steaua de rating
val SeedGreen = Color(0xFF3DD68C)    // Seederi
val PeerAmber = Color(0xFFF5A524)    // Peeri
val Quality4K = Color(0xFFE8B44C)
val Quality1080 = Color(0xFF4C9AFF)
val Quality720 = Color(0xFF3DD68C)
