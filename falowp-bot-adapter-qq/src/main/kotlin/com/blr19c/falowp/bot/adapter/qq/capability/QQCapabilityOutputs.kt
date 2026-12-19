package com.blr19c.falowp.bot.adapter.qq.capability

/**
 * 原始平台响应的返回说明,保留扩展方法的JSON字段名和额外平台字段
 */
internal object QQCapabilityOutputs {
    const val MESSAGE = """
        {
          "type": "object",
          "description": "QQ 发送接口的原始响应，接口成功不代表接收方已收到或阅读。平台未返回的字段不补造",
          "properties": {
            "id": {"type": "string", "description": "平台返回的消息 ID，可用于撤回"},
            "timestamp": {"type": ["string", "integer"], "description": "平台返回的消息时间，保持原始格式"},
            "ext_info": {
              "type": "object",
              "description": "平台消息扩展信息",
              "properties": {
                "ref_idx": {"type": "string", "description": "平台提供的消息引用索引"}
              },
              "additionalProperties": true
            }
          },
          "additionalProperties": true
        }
    """

    const val ACTION = """
        {
          "type": "object",
          "description": "QQ 操作接口的原始响应，无响应正文时返回空对象。HTTP 或业务错误由客户端抛出异常",
          "properties": {
            "code": {"type": "integer", "description": "平台业务状态码，返回时为 0 表示成功"},
            "message": {"type": "string", "description": "平台返回的状态说明"}
          },
          "additionalProperties": true
        }
    """

    const val MEDIA = """
        {
          "type": "object",
          "description": "QQMedia 上传结果，绑定目标会话，保留原始平台响应。上传不发送消息",
          "properties": {
            "fileInfo": {"type": "string", "description": "发送富媒体时使用的文件令牌，不能跨目标复用"},
            "fileUuid": {"type": "string", "description": "平台文件标识，平台未提供时为空字符串"},
            "sourceId": {"type": "string", "description": "上传目标的用户或群 OpenID"},
            "sourceType": {"type": "string", "enum": ["PRIVATE", "GROUP"], "description": "绑定目标的会话类型"},
            "expiresAt": {"type": ["integer", "null"], "description": "过期时间的 Unix 毫秒值，null 或字段省略表示平台声明长期有效"},
            "raw": {
              "type": "object",
              "description": "完整上传响应，平台扩展字段原样保留",
              "properties": {
                "file_info": {"type": "string", "description": "平台文件令牌"},
                "file_uuid": {"type": "string", "description": "平台文件标识，可能不返回"},
                "ttl": {"type": ["integer", "string"], "description": "有效期秒数，允许平台以数字字符串返回。0 表示长期有效"}
              },
              "required": ["file_info", "ttl"],
              "additionalProperties": true
            }
          },
          "required": ["fileInfo", "fileUuid", "sourceId", "sourceType", "raw"],
          "additionalProperties": false
        }
    """
}
