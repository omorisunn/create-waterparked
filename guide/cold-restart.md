# Roller save verification · 滚道存档验证

## 滚道和水滑梯铆钉的跨进程存档测试

在开发环境用一个新名字连续运行两次相同命令。名字包含 1 至 32 个小写英文字母、数字、短横线或下划线，以字母或数字开头。请单独运行，两个阶段之间保留构建目录。

```sh
./gradlew -PpoolColdRestart=deck01 runGameTestServer
./gradlew -PpoolColdRestart=deck01 runGameTestServer
```

第一轮在 `build/run-cold-deck01` 创建独立测试世界。两段跨区块滚道和一枚旋转过的铆钉在装配当刻保存。服务器正常关停后，输出 `Waterparked cold restart WRITE passed (deck01)`。第二轮从磁盘读取同一世界，在原点附近区块未运行时核对装置编号、货道、铆钉连接和回收物品数量。成功时输出 `Waterparked cold restart VERIFY passed (deck01)`。重测时换一个新名字。遇到失败请保留这个目录和其中的 `logs/latest.log`。

## Roller and rivet cold restart check

Run the same command twice with a fresh name in the development workspace. Use 1 to 32 lowercase letters, digits, hyphens or underscores, starting with a letter or digit. Run this check separately and keep its build directory between invocations.

```sh
./gradlew -PpoolColdRestart=deck01 runGameTestServer
./gradlew -PpoolColdRestart=deck01 runGameTestServer
```

The first process saves two cross-chunk roller decks and a rotated wall rivet in their placement tick in `build/run-cold-deck01`. After a clean shutdown, expect `Waterparked cold restart WRITE passed (deck01)`. The second process loads the same world from disk with the origin inactive. It checks the saved IDs, both inventory lanes, the rivet attachment and the exact items recovered. Success prints `Waterparked cold restart VERIFY passed (deck01)`. Choose a fresh name to repeat the test. Keep the run directory and its `logs/latest.log` if a check fails.
