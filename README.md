# 飞机雷达

把家里闲置的旧安卓手机插上电，变成一块常亮的观察屏，看天上飞过的飞机。

这是一款个人、非商业用途的安卓应用。版本 1.3，包名 `com.stmac.planeradar`。画面只围着你自己选的位置转，不预设任何城市。保存位置之前，不会去拉飞机数据。

最低系统是 Android 7（minSdk 24）。竖屏和横屏都有布局（`screenOrientation="fullUser"`，另有 `layout-land`）。界面沉浸显示。插上电源时屏幕保持常亮，拔掉电源后不再强制常亮。

## 设定位置

右上角是「设定位置」。在保存一个位置之前，不会自动挑一座城市，也不会开始拉取飞机。

1. 使用当前位置（会请求定位权限）。
2. 用 Nominatim 搜索城市或地点。两次查询至少间隔 1.1 秒，并注明 © OpenStreetMap contributors。
3. 直接输入十进制纬度和经度。

拒绝定位权限不影响搜索和手输坐标。换了位置之后，坐标、地图和数据请求都会改到新的中心。

## 数据从哪来

飞机先问 adsb.fi（`opendata.adsb.fi`，约 150 海里），失败或被限速时再问 adsb.lol。正常大约 30 秒刷新一次；走备用源时大约 3 分钟一次。遇到 HTTP 429 会按 `Retry-After` 等待。失败时仍保留上一批飞机。范围内没有飞机时显示「这个范围里现在没有收到飞机」。

地图是当前位置周围的一小片 OpenStreetMap 瓦片，加上深绿色的军事风格着色，大约缓存一周。画面上注明「地图 © OpenStreetMap contributors」。

## 不要拿来保证飞行安全

这款应用只供个人看看热闹，不是飞行安全工具。位置和高度都可能延迟、缺漏或不准，不能用来决定怎么飞。

## 署名

- 飞机：adsb.fi，备用 adsb.lol
- 地图与地名：© OpenStreetMap contributors（瓦片与 Nominatim）

## 安装已发布的 APK

Release 里的安装包是调试签名，文件名 `plane-radar-1.3.apk`。如果手机上已经装过签名不同的同包名应用，需要先卸载再装。

## 自己编译

需要 Android SDK 35 和 JDK 17。在本机 `local.properties` 里写上 `sdk.dir`，然后：

```
./gradlew :plane-radar:assembleDebug
```

调试包会用 Android 调试证书签名。仓库里没有密钥库，也没有签名口令。

## 相关项目

同一类观察屏的另一个仓库：https://github.com/Stephenyan2022/su-sea-ships

## 许可

源代码使用 MIT 许可证，见 `LICENSE`。飞机航迹、地图瓦片和地名仍遵守各自提供方的条款，不因这份源代码许可而改变。
