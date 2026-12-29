package io.github.lordeve.xgifsaver.core

/** 从 X 分享出来的文字里找出帖子编号。 */
object PostLink {
    // 只认 /status/ 后面的数字，这样 x.com、twitter.com 以及各种镜像域名都能用。
    private val STATUS = Regex("""https?://[^\s/]+/(?:[^\s?#]*/)?status(?:es)?/(\d{1,20})""", RegexOption.IGNORE_CASE)
    private val SHORT = Regex("""https?://t\.co/[A-Za-z0-9]+""", RegexOption.IGNORE_CASE)

    fun postId(text: String): String? = STATUS.find(text)?.groupValues?.get(1)

    /** t.co 短链接，需要联网展开后才能知道是哪个帖子。 */
    fun shortLink(text: String): String? =
        SHORT.find(text)?.value?.replaceFirst(Regex("^http:", RegexOption.IGNORE_CASE), "https:")
}
