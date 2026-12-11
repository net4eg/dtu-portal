package com.ziad.dtuportal;

/**
 * Where the files section reads from.
 *
 * One normal Drive folder holds everything the section shows, shared so that anyone with the
 * link can view it. The app has no account of its own: it lists that folder with a key that is
 * allowed to call the Drive API and nothing else, which is why the folder has to stay readable
 * to anyone holding the link.
 */
final class FilesConfig {

    /** The folder in Ziad's Drive. Change it here and the whole section follows. */
    static final String FOLDER_ID = "11r8X1pUrFl4LM6u5UjRxix3u8_bXn5Bd";

    /** Drive API key, restricted to the Drive API in the Cloud project behind the app. */
    static final String API_KEY = "AIzaSyAntLXLtrGgMvLqj5kDknpm5wSSln-GxRU";

    /** The package the app is installed as. Drive requests name it so the key can be tied to it. */
    static final String ANDROID_PACKAGE = "com.ziad.dtuportal";

    /**
     * SHA-1 of the release signing certificate, in the shape Google's own clients send it:
     * uppercase hex, no colons. It must stay the fingerprint of the certificate every published
     * build is signed with, or the app stops being recognised once the key is tied to it.
     */
    static final String CERT_SHA1 = "FD8E783465233ADF1679D8F0B4E9BC618DED39F2";

    private FilesConfig() {
    }
}
