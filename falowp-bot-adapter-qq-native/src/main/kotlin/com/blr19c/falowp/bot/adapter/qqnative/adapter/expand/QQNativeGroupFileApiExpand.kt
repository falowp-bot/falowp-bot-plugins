@file:CapabilityCategory("群文件")

package com.blr19c.falowp.bot.adapter.qqnative.adapter.expand

import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeBotApi
import com.blr19c.falowp.bot.adapter.qqnative.adapter.capability.NativeCapabilityPolicy
import com.blr19c.falowp.bot.system.capability.annotation.Capability
import com.blr19c.falowp.bot.system.capability.annotation.CapabilityCategory
import com.blr19c.falowp.bot.adapter.qqnative.adapter.capability.NativeCapabilityScope
import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model.*
import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.api.SendMessage
import java.net.URI
import java.nio.file.Path

/**
 * 分页查询群文件，folderId 为空时查询根目录
 */
@Capability(
    id = "qqnative.getGroupFiles", name = "分页查询群文件，folderId 为空时查询根目录",
    auth = ApiAuth.ORDINARY_MEMBER, readOnly = true
)
@NativeCapabilityPolicy(scope = NativeCapabilityScope.GROUP, defaults = ["groupId=source"])
suspend fun QQNativeBotApi.getGroupFiles(
    groupId: String = receiveMessage.source.id, folderId: String = "",
    startIndex: Int = 0, count: Int = 100
): QQNativeGroupFilePage = expandRequest<QQNativeGroupFilePage>(
    "group_files_list",
    mapOf("group_id" to groupId, "folder_id" to folderId, "start" to startIndex, "count" to count)
).let { page ->
    page.copy(
        groupId = groupId,
        folderId = folderId,
        count = count,
        files = page.files.map { it.copy(groupId = groupId) },
        folders = page.folders.map { it.copy(groupId = groupId) })
}

/**
 * 查询群文件数量和空间用量
 */
@Capability(
    id = "qqnative.getGroupFileSpace", name = "查询群文件数量和空间用量",
    auth = ApiAuth.ORDINARY_MEMBER, readOnly = true
)
@NativeCapabilityPolicy(scope = NativeCapabilityScope.GROUP, defaults = ["groupId=source"])
suspend fun QQNativeBotApi.getGroupFileSpace(groupId: String = receiveMessage.source.id): QQNativeGroupFileSpace =
    expandRequest("group_files_space", mapOf("group_id" to groupId))

/**
 * 查询单个群文件的详情
 */
@Capability(
    id = "qqnative.getGroupFile", name = "查询单个群文件的详情",
    auth = ApiAuth.ORDINARY_MEMBER, readOnly = true
)
@NativeCapabilityPolicy(scope = NativeCapabilityScope.GROUP, defaults = ["groupId=source"])
suspend fun QQNativeBotApi.getGroupFile(fileId: String, groupId: String = receiveMessage.source.id): QQNativeGroupFile =
    expandRequest<QQNativeGroupFile>(
        "group_files_info",
        mapOf("group_id" to groupId, "file_id" to fileId)
    ).copy(groupId = groupId)

/**
 * 获取群文件临时下载地址
 */
@Capability(
    id = "qqnative.getGroupFileUrl", name = "获取群文件临时下载地址",
    auth = ApiAuth.ORDINARY_MEMBER, readOnly = true
)
@NativeCapabilityPolicy(scope = NativeCapabilityScope.GROUP, defaults = ["groupId=source"])
suspend fun QQNativeBotApi.getGroupFileUrl(fileId: String, groupId: String = receiveMessage.source.id): String =
    expandRequest("group_files_url", mapOf("group_id" to groupId, "file_id" to fileId))

/**
 * 在群文件根目录创建文件夹
 */
@Capability(
    id = "qqnative.createGroupFolder", name = "在群文件根目录创建文件夹",
    auth = ApiAuth.MANAGER, readOnly = false
)
@NativeCapabilityPolicy(scope = NativeCapabilityScope.GROUP, defaults = ["groupId=source"])
suspend fun QQNativeBotApi.createGroupFolder(
    name: String,
    groupId: String = receiveMessage.source.id
): QQNativeGroupFolder =
    expandRequest<QQNativeGroupFolder>("group_files_create_folder", mapOf("group_id" to groupId, "name" to name)).copy(
        groupId = groupId
    )

/**
 * 删除群文件夹及其内容
 */
@Capability(
    id = "qqnative.deleteGroupFolder", name = "删除群文件夹及其内容",
    auth = ApiAuth.MANAGER, readOnly = false
)
@NativeCapabilityPolicy(scope = NativeCapabilityScope.GROUP, defaults = ["groupId=source"])
suspend fun QQNativeBotApi.deleteGroupFolder(folderId: String, groupId: String = receiveMessage.source.id) =
    expandUnit("group_files_delete_folder", mapOf("group_id" to groupId, "folder_id" to folderId))

/**
 * 删除群文件，业务标识从文件详情读取
 */
@Capability(
    id = "qqnative.deleteGroupFile", name = "删除群文件，业务标识从文件详情读取",
    auth = ApiAuth.MANAGER, readOnly = false
)
@NativeCapabilityPolicy(scope = NativeCapabilityScope.GROUP, defaults = ["groupId=source"])
suspend fun QQNativeBotApi.deleteGroupFile(fileId: String, groupId: String = receiveMessage.source.id) =
    expandUnit("group_files_delete", mapOf("group_id" to groupId, "file_id" to fileId))

/**
 * 移动群文件，目录标识使用列表接口的返回值，根目录传 /
 */
@Capability(
    id = "qqnative.moveGroupFile", name = "移动群文件，目录标识使用列表接口的返回值，根目录传 /",
    auth = ApiAuth.MANAGER, readOnly = false
)
@NativeCapabilityPolicy(scope = NativeCapabilityScope.GROUP, defaults = ["groupId=source"])
suspend fun QQNativeBotApi.moveGroupFile(
    fileId: String, fromFolder: String, toFolder: String,
    groupId: String = receiveMessage.source.id
) = expandUnit(
    "group_files_move",
    mapOf("group_id" to groupId, "file_id" to fileId, "from" to fromFolder, "to" to toFolder)
)

/**
 * 重命名群文件，folderId 为文件当前所在目录
 */
@Capability(
    id = "qqnative.renameGroupFile", name = "重命名群文件，folderId 为文件当前所在目录",
    auth = ApiAuth.MANAGER, readOnly = false
)
@NativeCapabilityPolicy(scope = NativeCapabilityScope.GROUP, defaults = ["groupId=source"])
suspend fun QQNativeBotApi.renameGroupFile(
    fileId: String, name: String, folderId: String = "/",
    groupId: String = receiveMessage.source.id
) = expandUnit(
    "group_files_rename",
    mapOf("group_id" to groupId, "file_id" to fileId, "name" to name, "folder_id" to folderId)
)

/**
 * 将临时群文件转为永久群文件
 */
@Capability(
    id = "qqnative.saveGroupFile", name = "将临时群文件转为永久群文件",
    auth = ApiAuth.MANAGER, readOnly = false
)
@NativeCapabilityPolicy(scope = NativeCapabilityScope.GROUP, defaults = ["groupId=source"])
suspend fun QQNativeBotApi.saveGroupFile(fileId: String, groupId: String = receiveMessage.source.id) =
    expandUnit("group_files_save", mapOf("group_id" to groupId, "file_id" to fileId))

/**
 * 上传本地文件到指定群文件夹
 */
@Suppress("unused")
suspend fun QQNativeBotApi.uploadGroupFile(
    file: Path, name: String = file.fileName.toString(), folderId: String = "",
    groupId: String = receiveMessage.source.id
) = uploadGroupFile(file.toUri(), name, folderId, groupId)

/**
 * 下载并上传远程文件到指定群文件夹
 */
@Capability(
    id = "qqnative.uploadGroupFile", name = "上传本地或远程文件到群文件夹，file 使用 file:// 或 https:// URI",
    auth = ApiAuth.MANAGER, readOnly = false
)
@NativeCapabilityPolicy(scope = NativeCapabilityScope.GROUP, defaults = ["groupId=source"])
suspend fun QQNativeBotApi.uploadGroupFile(
    file: URI, name: String, folderId: String = "",
    groupId: String = receiveMessage.source.id
) = sendGroup(
    SendMessage.builder().append(QQNativeFileMessage(file, name, folderId)).build(),
    sourceId = groupId
)


/**
 * 继续读取同一目录下的群文件
 */
@Capability(
    id = "qqnative.nextGroupFiles", name = "继续读取同一目录下的群文件",
    auth = ApiAuth.ORDINARY_MEMBER, readOnly = true
)
@NativeCapabilityPolicy(scope = NativeCapabilityScope.GROUP)
suspend fun QQNativeBotApi.nextGroupFiles(page: QQNativeGroupFilePage): QQNativeGroupFilePage {
    require(!page.complete) { "群文件已读完" }
    return getGroupFiles(page.groupId, page.folderId, page.nextIndex, page.count)
}

/**
 * 获取查询到的群文件下载地址
 */
@Suppress("unused")
suspend fun QQNativeBotApi.getGroupFileUrl(file: QQNativeGroupFile): String = getGroupFileUrl(file.id, file.groupId)

/**
 * 删除查询到的群文件
 */
@Suppress("unused")
suspend fun QQNativeBotApi.deleteGroupFile(file: QQNativeGroupFile) = deleteGroupFile(file.id, file.groupId)

/**
 * 删除查询到的群文件夹
 */
@Suppress("unused")
suspend fun QQNativeBotApi.deleteGroupFolder(folder: QQNativeGroupFolder) = deleteGroupFolder(folder.id, folder.groupId)

/**
 * 重命名查询到的群文件
 */
@Suppress("unused")
suspend fun QQNativeBotApi.renameGroupFile(file: QQNativeGroupFile, name: String) =
    renameGroupFile(file.id, name, file.folderId, file.groupId)

/**
 * 将查询到的群文件移到同群文件夹
 */
@Suppress("unused")
suspend fun QQNativeBotApi.moveGroupFile(file: QQNativeGroupFile, folder: QQNativeGroupFolder) {
    require(file.groupId == folder.groupId) { "群文件不能跨群移动" }
    moveGroupFile(file.id, file.folderId, folder.id, file.groupId)
}
