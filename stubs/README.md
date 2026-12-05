# Xposed API 编译期桩（compile-only stubs）

这里是一份 **只用于 javac 编译** 的 Xposed API（API 82）类签名桩：

- `IXposedHookLoadPackage`
- `XC_MethodHook` / `XC_MethodReplacement`
- `XposedBridge` / `XposedHelpers`
- `XC_LoadPackage.LoadPackageParam`

它们**不会被打进 APK**：`scripts/build.py` 先用它们把模块源码编译成 `.class`，
再用 `d8` 只把 `app/` 下的类转成 `classes.dex`，运行时 `de.robv.android.xposed.*`
由 LSPosed 在目标进程里提供真正的实现。

这样做的原因：

1. 不依赖 Gradle / Maven / jitpack，离线也能构建；
2. 不需要下载 `api-82.jar`；
3. 仓库里只有我们自己写的几行签名，不涉及第三方代码分发。

如果以后迁移到 Gradle，把 `stubs/` 去掉，改成：

```groovy
dependencies {
    compileOnly "de.robv.android.xposed:api:82"
}
```

即可。
