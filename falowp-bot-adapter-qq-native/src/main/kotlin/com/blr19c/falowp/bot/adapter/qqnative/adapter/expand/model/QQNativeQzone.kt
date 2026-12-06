package com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model

/**
 * 空间用户
 */
data class QQNativeQzoneUser(
    /**
     * 用户 QQ 号
     */
    val id: String,

    /**
     * QQ 原生用户 UID，接口未返回时为空
     */
    val uid: String? = null,

    /**
     * 用户昵称，接口未返回时为空
     */
    val nickname: String? = null
)

/**
 * 空间富文本片段，未知类型保留 type
 */
data class QQNativeQzoneContent(
    /**
     * QQ 原生富文本片段类型，保留未知类型的原始值
     */
    val type: Int,

    /**
     * 片段中的文本，接口未返回时为空
     */
    val text: String?,

    /**
     * 片段中的显示名称，接口未返回时为空
     */
    val name: String?,

    /**
     * 片段关联的用户 QQ 号，接口未返回时为空
     */
    val userId: String?,

    /**
     * 片段关联的链接地址，接口未返回时为空
     */
    val url: String?
)

/**
 * 空间媒体，视频封面与图片分别记录
 */
data class QQNativeQzoneMedia(
    /**
     * QQ 原生媒体类型
     */
    val type: Int,

    /**
     * 媒体资源地址，接口未返回时为空
     */
    val url: String?,

    /**
     * 缩略图或视频封面地址，接口未返回时为空
     */
    val thumbnail: String?,

    /**
     * 宽度，单位为像素，接口未返回时为空
     */
    val width: Int?,

    /**
     * 高度，单位为像素，接口未返回时为空
     */
    val height: Int?
)

/**
 * 空间动态及后续操作所需的引用
 */
data class QQNativeQzoneFeed(
    /**
     * 动态发布者，接口未返回时为空
     */
    val user: QQNativeQzoneUser?,

    /**
     * 正文内容，接口未返回时为空
     */
    val content: String?,

    /**
     * 发布时间，Unix 时间戳，单位为秒，接口未返回时为空
     */
    val time: Long?,

    /**
     * 点赞、评论等操作所需的动态引用，无法构造引用时为空
     */
    val reference: QQNativeQzoneReference?,

    /**
     * 按原始顺序排列的富文本片段
     */
    val parts: List<QQNativeQzoneContent>,

    /**
     * 动态中的图片和视频
     */
    val media: List<QQNativeQzoneMedia>,

    /**
     * 点赞数量，接口未返回时为空
     */
    val likeCount: Long?,

    /**
     * 评论数量，接口未返回时为空
     */
    val commentCount: Long?,

    /**
     * 当前账号是否已点赞，接口未返回时为空
     */
    val liked: Boolean?
) {
    /**
     * 动态发布者 QQ 号，发布者信息缺失时为空
     */
    val userId: String? get() = user?.id
}

/**
 * 完整动态引用，context 是不透明协议上下文，直接传回扩展即可
 */
data class QQNativeQzoneReference(
    /**
     * 绑定的登录账号 QQ 号，后续操作需使用同一账号
     */
    val accountId: String,

    /**
     * 动态发布者 QQ 号，接口未返回时为空
     */
    val userId: String?,

    /**
     * 动态标识，接口未返回时为空
     */
    val postId: String?,

    /**
     * 动态的完整协议上下文，后续操作原样传回，无需解析
     */
    val context: String
)

/**
 * 一页空间动态，nextCursor 仅适用于当前账号和相同查询
 */
data class QQNativeQzoneFeedPage(
    /**
     * 本页动态列表
     */
    val feeds: List<QQNativeQzoneFeed>,

    /**
     * 下一页游标，仅用于当前账号及原查询，无法继续翻页时为空
     */
    val nextCursor: String?,

    /**
     * 本页对应的查询范围，续页时保持不变
     */
    val query: QQNativeQzoneFeedQuery
)

/**
 * 动态列表查询范围，续页时无需重新指定目标用户
 */
data class QQNativeQzoneFeedQuery(
    /**
     * 绑定的登录账号 QQ 号，后续操作需使用同一账号
     */
    val accountId: String,

    /**
     * 查询目标的 QQ 号
     */
    val userId: String,

    /**
     * 是否查询好友动态，为 false 时查询目标用户的动态
     */
    val friends: Boolean
)

/**
 * 评论或回复，context 用于继续回复及查询子回复，不需要调用方解析
 */
data class QQNativeQzoneComment(
    /**
     * 评论或回复标识
     */
    val id: String,

    /**
     * 评论或回复的作者，接口未返回时为空
     */
    val user: QQNativeQzoneUser?,

    /**
     * 正文内容，接口未返回时为空
     */
    val content: String?,

    /**
     * 按原始顺序排列的富文本片段
     */
    val parts: List<QQNativeQzoneContent>,

    /**
     * 子回复数量，接口未返回时为空
     */
    val replyCount: Long?,

    /**
     * 回复及查询子回复所需的协议上下文，原样传回扩展
     */
    val context: String,

    /**
     * 所属动态引用，用于继续回复和查询，未绑定动态时为空
     */
    val reference: QQNativeQzoneReference? = null
)

/**
 * 一页评论或回复，reference 用于继续交互
 */
data class QQNativeQzoneCommentPage(
    /**
     * 评论所属的动态引用
     */
    val reference: QQNativeQzoneReference,

    /**
     * 本页评论或回复列表
     */
    val comments: List<QQNativeQzoneComment>,

    /**
     * 下一页游标，无法继续翻页时为空
     */
    val nextCursor: String?,

    /**
     * 查询子回复时对应的父评论，查询顶层评论时为空
     */
    val parent: QQNativeQzoneComment? = null
)

/**
 * 说说可见范围
 */
enum class QQNativeQzoneVisibility(
    /**
     * 空间 RPC 接口使用的可见范围值
     */
    val flag: Int,

    /**
     * 空间网页接口使用的可见范围值
     */
    val webValue: Int
) {
    /**
     * 所有人可见
     */
    PUBLIC(1, 1),

    /**
     * 好友可见
     */
    FRIENDS(2, 4),

    /**
     * 指定好友可见
     */
    SELECTED_FRIENDS(3, 16),

    /**
     * 排除指定好友
     */
    EXCLUDE_FRIENDS(4, 128),

    /**
     * 仅自己可见
     */
    SELF(5, 64)
}
