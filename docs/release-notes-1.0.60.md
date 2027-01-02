# Radio-Oracle 1.0.60

## Results on desktop and Android

- Publish standings and splits for orienteering Classic, Sprint and Score-O, and Radio-O Classic, Foxoring and Sprint. Score-O shows points and overtime penalties when available.
- Radio-O diagrams show the ideal route and follow required turns between stations. Course lengths and elevation profiles include those turns. Sprint distinguishes the fast loop. Printed results, PDF and CSV use the same fox names, **Sp** and **B** as the website.
- Review the destination and retained results before publishing. Use a private, single-use QR code on trusted Wi-Fi to [transfer Cloudflare settings to Android](race-day-workflow.md#5-review-publish-and-archive). Keep the code separate from Race Files.

## Desktop registration

Import registrations from authorized WordPress events and review changes before applying them. With permission, use the same Registration token in **Organizer Check-in** to find a participant’s phone number or vehicle. An expiring offline copy keeps personal information available at events without internet access. See the [registration guide](wordpress-registration.md).

## Android release notes

Publish results for six orienteering and Radio-O formats, including Score-O. Show fox names, route bends and elevation profiles when course data is available. Scan a one-time desktop QR code to transfer Cloudflare settings securely. Radio-Oracle remembers the off-course punch setting and verifies SPORTident station history erasure.

## Standards review

**compatible** with the [reviewed radio-o-standards revision](https://github.com/AROB-CR/radio-o-standards/tree/83eeaa413c6b0b7a0564247b45a1d93cfd5fc3c1) for these changes. The IOF 3.0 exports use the standard Score elements. Live and final JSON omit the optional `punch_count` when an imported net is unknown and preserve an explicit zero. Registration links and publishing credentials add no ARDF interchange fields.
