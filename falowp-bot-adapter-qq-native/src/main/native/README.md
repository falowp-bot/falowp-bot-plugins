# NTQQ 二进制转换补丁

目标为 Linux NTQQ `3.2.36-55173`，官网发布日期 2026-12-02

补丁只保留 SSO 请求与响应的原始字节，客户端版本校验位于 Kotlin 会话入口，`wrapper.node` 的 SHA-256 校验位于 `packet-bridge.cjs`

| 项目 | ARM64 | x64 |
| --- | --- | --- |
| 登录 AppID | 537404843 | 537404842 |
| Buffer 转换入口 | `0x4b9dc2c` | `0x6f9e300` |
| SSO 响应字符串转换返回地址 | `0x188fe94` | `0x3ab8d55` |
| `napi_create_string_utf8` GOT | `0x8d51758` | `0x9251b40` |
| wrapper SHA-256 | `c4753e5d8617511d404c2913291ab51db38668eeceaed397f798080987ef6a44` | `81e4fc55328996902706dedecddb145114a74bf805702632ac6685027bd23c77` |

## 定位依据

- 安装包内 `package.json` 的完整版本为 `3.2.36-55173`
- AppID 读取各架构 `major.node` 的 `QQAppId/` 标记，两个标记的值一致
- 转换入口保留 N-API 类型分支和 libc++ 字符串返回 ABI，入口覆盖指令不含相对寻址
- 响应转换位于 `NodeISendSsoCmdReqCallback.cpp` 回调中，转换结果写入 `rsp` 属性
- GOT 地址对应 ELF 动态重定位中的 `napi_create_string_utf8`
- 加载补丁前同时核对 SHA-256 和入口机器码，不通过时拒绝加载

## 重建

在装有 N-API 头文件及 GCC 交叉编译器的 Linux 中执行

```sh
sh src/main/native/build.sh arm64 x64
```

可通过 `ARM64_CC`、`X64_CC` 和 `NODE_INCLUDE` 指定编译器及头文件目录

2026-12-06 使用 Ubuntu Noble 的 GCC 13 重建两个架构的补丁，ARM64 运行验证覆盖长度 0、1、22、23、255、4096 的任意字节 Buffer，以及原始字符串转换分支；已通过新版客户端获取登录二维码，尚未进行登录后的 SSO 网络回读验收
