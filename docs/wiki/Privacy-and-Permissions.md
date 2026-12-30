Lirivon has no account, no ads and no analytics. Your library stays on your phone, unless you turn on a cloud backup.

## What goes over the internet

| When | Where |
| --- | --- |
| You open or download a web page | The site itself. In Normal Web, also the ads and trackers it loads. [Clean Web](https://github.com/arv-qa/LirivonReader/wiki/Reading-Modes) blocks those |
| You add a book by a link | The address you gave, such as Google Drive |
| You add a web novel, or tap Check for new, Refresh all or Edit address | The novel's site, for its page and its cover |
| Reader Mode shows a chapter with pictures, or you save one | The sites those pictures are on |
| You tap Define or Translate | Google, for the text you selected |
| Read aloud goes on to a chapter that isn't on your phone | The novel's site |
| You open the app or come back to it, once a day, and when you tap Check for updates | GitHub, to read this project's releases |
| You turn on [Cloud backup](https://github.com/arv-qa/LirivonReader/wiki/Backups-and-Storage#cloud-backup) | The cloud you chose, through its own app |
| You choose to send feedback | GitHub, in your browser, once you submit the form |

Pages inside book files can't run scripts or load anything from the internet.

If Android's own backup is turned on for your phone, it can copy the app's library to your Google account. It leaves out website sign-ins and everything in [incognito mode](https://github.com/arv-qa/LirivonReader/wiki/Incognito-Mode).

## Permissions

| Permission | Why |
| --- | --- |
| Internet and network state | To load pages, and to tell Wi-Fi from mobile data for **Wi-Fi only** downloads |
| Access to all files (storage access on Android 10) | Only for the [Lirivon folder](https://github.com/arv-qa/LirivonReader/wiki/Backups-and-Storage). You can say no |
| Notifications | New versions, downloads and read aloud |
| Foreground services and wake lock | So downloads and read aloud go on with the screen off |
| Run after a restart | So the daily update check goes on |
| Biometrics | To unlock incognito mode. The app never sees your fingerprint |

## Good to know

- Automatic, cloud and manual backup files aren't encrypted, and they list what you read.
- [Reading stats](https://github.com/arv-qa/LirivonReader/wiki/Reading-Stats) are counted and kept on your phone, and are in those backups. You can turn them off and clear them.
- Sites you open see your visits, as in any browser, in incognito mode too.
- To report a security problem privately, use [Report a vulnerability](https://github.com/arv-qa/LirivonReader/security) on GitHub rather than a public issue.
