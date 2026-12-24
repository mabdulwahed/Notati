package io.github.mabdulwahed.notati.ui

import io.github.mabdulwahed.notati.R

/** The icons a folder can have, by the name kept in it. */
val FOLDER_ICONS = linkedMapOf(
    "folder" to R.drawable.ic_folder, "briefcase" to R.drawable.ic_briefcase, "rocket" to R.drawable.ic_rocket, "users" to R.drawable.ic_users,
    "user" to R.drawable.ic_user, "house" to R.drawable.ic_house, "heart" to R.drawable.ic_heart, "star" to R.drawable.ic_star,
    "book-open" to R.drawable.ic_book_open, "graduation-cap" to R.drawable.ic_graduation_cap, "lightbulb" to R.drawable.ic_lightbulb, "calendar" to R.drawable.ic_calendar,
    "shopping-cart" to R.drawable.ic_shopping_cart, "wallet" to R.drawable.ic_wallet, "utensils" to R.drawable.ic_utensils, "dumbbell" to R.drawable.ic_dumbbell,
    "plane" to R.drawable.ic_plane, "car" to R.drawable.ic_car, "camera" to R.drawable.ic_camera, "music" to R.drawable.ic_music,
    "code-xml" to R.drawable.ic_code_xml, "wrench" to R.drawable.ic_wrench, "gift" to R.drawable.ic_gift, "globe" to R.drawable.ic_globe,
    "stethoscope" to R.drawable.ic_stethoscope, "leaf" to R.drawable.ic_leaf, "baby" to R.drawable.ic_baby, "gamepad-2" to R.drawable.ic_gamepad_2,
    "moon-star" to R.drawable.ic_moon_star, "file-text" to R.drawable.ic_file_text,
)
fun folderIcon(name: String?) = FOLDER_ICONS[name] ?: R.drawable.ic_folder
