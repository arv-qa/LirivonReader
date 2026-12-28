Every page can be shown in one of three modes. Three buttons under the novel's name switch between them at any time.

| Clean Web, with the download menu open | Reader Mode | Normal Web |
| :-: | :-: | :-: |
| <img src="https://raw.githubusercontent.com/wiki/arv-qa/LirivonReader/images/clean-web.png" width="250" alt="Drawn preview: Clean Web, with the download menu open"> | <img src="https://raw.githubusercontent.com/wiki/arv-qa/LirivonReader/images/reader.png" width="250" alt="Drawn preview: Reader Mode"> | <img src="https://raw.githubusercontent.com/wiki/arv-qa/LirivonReader/images/normal-web.png" width="250" alt="Drawn preview: Normal Web"> |

| | Mode | What you see |
| :-: | --- | --- |
| <img src="https://raw.githubusercontent.com/wiki/arv-qa/LirivonReader/images/icons/clean_web.png" width="20" height="20" align="top" alt="Clean"> | **Clean Web** | The novel's own website, with ads and trackers filtered out. Links and chapter lists still work. |
| <img src="https://raw.githubusercontent.com/wiki/arv-qa/LirivonReader/images/icons/reader_mode.png" width="20" height="20" align="top" alt="Reader"> | **Reader Mode** | Just the chapter text, in a calm layout, with a progress bar and Previous and Next. See [Reader Mode](https://github.com/arv-qa/LirivonReader/wiki/Reader-Mode). |
| <img src="https://raw.githubusercontent.com/wiki/arv-qa/LirivonReader/images/icons/normal_web.png" width="20" height="20" align="top" alt="Normal"> | **Normal Web** (default) | The website exactly as its owner built it, ads and pop-ups included, so it always loads. |

## What Clean Web blocks

- **Ads and trackers** named by the EasyList and EasyPrivacy lists, before they load.
- **Leftover ad boxes** on the page, including ones added later.
- **Pop-up windows** and endless pop-up messages.
- **Redirects** that send you to another site without a tap, and pages the filter lists name.

In every mode, including Normal Web, links that try to open other apps, such as the Play Store, don't open.

The filter lists come inside the app and are renewed with each new version.

## How the app remembers

- Lirivon remembers Clean Web or Normal Web **for each site**. A site you switch to Clean Web opens that way next time.
- Reader Mode opens only when you choose it. **Continue** opens a chapter in the mode you last read it in.
- Your place carries over. If you scrolled down a web page before tapping **Reader**, it opens at the same paragraph, and going back scrolls the web page to where you were reading.

If a page looks wrong or a button does nothing in Clean Web, switch to Normal Web for that page.
