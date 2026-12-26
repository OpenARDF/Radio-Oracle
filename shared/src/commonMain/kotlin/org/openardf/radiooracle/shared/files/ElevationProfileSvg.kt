/* MIT License - Copyright (c) 2026 OpenARDF contributors */
package org.openardf.radiooracle.shared.files

import org.openardf.radiooracle.shared.event.CourseElevationProfile
import org.openardf.radiooracle.shared.event.ProtectedCourseInfo
import kotlin.math.roundToInt

/** Portable vector chart for the public site and the offline printable report. */
internal fun CourseElevationProfile.svg(): String = buildString {
    val trace = points.joinToString(" ") { "${(66 + 540 * it.x).roundToInt()},${(146 - 102 * it.y).roundToInt()}" }
    append("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 640 198" role="img" aria-label="Elevation profile over $distance m, scale $low to $high m">
      <rect width="640" height="198" fill="white"/>
      <g font-family="Arial,sans-serif" font-size="17" fill="#334155">
        <text x="16" y="24" font-weight="bold">Elevation (m)</text>
        <path d="M66 44H606 M66 95H606 M66 146H606" stroke="#cbd5e1"/>
        <polygon points="66,146 $trace 606,146" fill="#d1eee8"/>
        <polyline points="$trace" fill="none" stroke="#09695f" stroke-width="2.5" stroke-linejoin="round"/>
        <path d="M66 44V146H606" fill="none" stroke="#64748b"/>
        <g text-anchor="end"><text x="58" y="50">$high</text><text x="58" y="151">$low</text></g>
        <g text-anchor="middle"><text x="66" y="170">0</text><text x="336" y="186">Distance (m)</text>
          <text x="606" y="170">$distance</text></g>
      </g></svg>""".trimIndent())
}

internal fun StringBuilder.appendElevationProfile(course: ProtectedCourseInfo?) {
    // Only the explicitly supplied course map authorizes inclusion in a printable copy.
    if (course != null) {
        val profile = CourseElevationProfile.from(course)
        if (profile != null) {
            append("""<figure style="max-width:640px;margin:8px 0;break-inside:avoid"><figcaption>Elevation profile · Saved course route</figcaption>""")
            append(profile.svg())
            append("</figure>")
        } else append("<p>${CourseElevationProfile.UNAVAILABLE}</p>")
    }
}
