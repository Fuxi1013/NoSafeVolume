package com.xtc.nosafevolume;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 去掉小天才桌面（com.xtc.i3launcher）连接蓝牙耳机后调大音量时弹出的
 * “听力保护提醒”对话框。
 *
 * 调用链（已通过反编译 + 真机实测确认）：
 *   AudioService --IVolumeController.displaySafeVolumeWarning()-->
 *   com.xtc.i3launcher.vf$a.displaySafeVolumeWarning() -->
 *   com.xtc.i3launcher.vf.b() -->
 *   startActivity(com.android.systemui.volume.VolumeDialogActivity)
 *
 * 弹窗的“确定”按钮最终调用：
 *   com.xtc.ultraframework.media.AudioManager.AudioManagerEx#disableSafeMediaVolume()
 * 该调用不但会关闭安全音量限制，还会把 AudioService 里被“挂起”的音量指令
 * （mPendingVolumeCommand）立刻执行，因此按一下音量键就能直接生效。
 *
 * 本模块把 vf.b() 和 VolumeDialogActivity.a() 都替换成“自动点确定”，
 * 于是弹窗不再出现，音量照常调节。
 *
 * 注意 1：AudioService.setStreamVolume() 里是先 postDisplaySafeVolumeWarning()、
 *         后写 mPendingVolumeCommand，所以这里延迟一小会儿再调用“确定”，
 *         保证被挂起的音量指令已经生成，第一下按键就能直接生效。
 *
 * 注意 2：com.xtc.i3launcher.vf 里有 4 个同名字段 “a”
 *         （Context / vf 单例 / String / vf$a），
 *         不能按名字取，必须按类型取 android.content.Context，
 *         否则 getInstance() 会收到 vf$a 而抛 NoSuchMethodError，
 *         导致安全音量关不掉、音量条拖动无反应。
 */
public class MainHook implements IXposedHookLoadPackage {

    private static final String TAG = "NoSafeVolume: ";
    private static final String TARGET_PACKAGE = "com.xtc.i3launcher";
    private static final String CLASS_VF = "com.xtc.i3launcher.vf";
    private static final String CLASS_DIALOG = "com.android.systemui.volume.VolumeDialogActivity";
    private static final String CLASS_AUDIO_MANAGER_EX =
            "com.xtc.ultraframework.media.AudioManager.AudioManagerEx";

    /** 等 AudioService 把 mPendingVolumeCommand 写好再“点确定”。 */
    private static final long DISABLE_DELAY_MS = 150L;

    /** 拖动音量条会连续触发回调，合并短时间内的重复调度。 */
    private static final long SCHEDULE_WINDOW_MS = 200L;
    private static volatile long sLastScheduleMs;

    /** 从 vf.a(Context) 里顺手记下的 Context，作为 vf.b() 的兜底。 */
    private static volatile Object sAppContext;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (!TARGET_PACKAGE.equals(lpparam.packageName)) {
            return;
        }
        final ClassLoader cl = lpparam.classLoader;
        XposedBridge.log(TAG + "loaded in " + lpparam.processName);

        // 1) 正常触发点：音量控制器回调 -> vf.b() -> 启动弹窗 Activity。
        //    直接改成“确认”，延迟一点点执行，不启动任何界面。
        try {
            Class<?> vf = XposedHelpers.findClass(CLASS_VF, cl);
            XposedHelpers.findAndHookMethod(vf, "b", new XC_MethodReplacement() {
                @Override
                protected Object replaceHookedMethod(MethodHookParam param) {
                    Object context = currentApplication();
                    if (context == null) {
                        context = sAppContext;
                    }
                    if (context == null) {
                        context = findContextField(param.thisObject);
                    }
                    if (context == null) {
                        XposedBridge.log(TAG + "vf.b: cannot resolve Context, skip");
                        return null;
                    }
                    long now = System.currentTimeMillis();
                    synchronized (MainHook.class) {
                        if (now - sLastScheduleMs < SCHEDULE_WINDOW_MS) {
                            return null;
                        }
                        sLastScheduleMs = now;
                    }
                    disableLater(context, cl, DISABLE_DELAY_MS);
                    return null;
                }
            });
            XposedBridge.log(TAG + "hooked " + CLASS_VF + ".b()");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook vf.b failed: " + t);
        }

        // 2) 兜底：万一弹窗 Activity 被其它路径拉起，也在它构造对话框前拦下。
        try {
            Class<?> dialog = XposedHelpers.findClass(CLASS_DIALOG, cl);
            XposedHelpers.findAndHookMethod(dialog, "a", new XC_MethodReplacement() {
                @Override
                protected Object replaceHookedMethod(MethodHookParam param) {
                    Object activity = param.thisObject;
                    // 不要在这个（主线程）回调里同步走 binder，否则会卡住界面；
                    // 关安全音量放到后台线程，Activity 立刻结束。
                    disableLater(activity, cl, 0L);
                    try {
                        XposedHelpers.callMethod(activity, "finish");
                    } catch (Throwable ignored) {
                    }
                    return null;
                }
            });
            XposedBridge.log(TAG + "hooked " + CLASS_DIALOG + ".a()");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook dialog.a failed: " + t);
        }

        // 3) 诊断用：vf.a() 是桌面把自己注册成音量控制器（setVolumeController）的入口。
        //    只记日志，不做任何修改，方便在 LSPosed 日志里确认蓝牙连接后是否走到这里。
        try {
            Class<?> vf = XposedHelpers.findClass(CLASS_VF, cl);
            XposedHelpers.findAndHookMethod(vf, "a", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    XposedBridge.log(TAG + "volume controller registered");
                }
            });
            XposedBridge.log(TAG + "hooked " + CLASS_VF + ".a()");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook vf.a failed: " + t);
        }

        // 4) 兜底记录 Context：vf.a(Context) 是静态工厂，蓝牙连接 / 启动时会被调用。
        try {
            Class<?> vf = XposedHelpers.findClass(CLASS_VF, cl);
            Class<?> contextClass = XposedHelpers.findClass("android.content.Context", cl);
            XposedHelpers.findAndHookMethod(vf, "a", contextClass, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args != null && param.args.length > 0 && param.args[0] != null) {
                        sAppContext = param.args[0];
                    }
                }
            });
            XposedBridge.log(TAG + "hooked " + CLASS_VF + ".a(Context)");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook vf.a(Context) failed: " + t);
        }
    }

    /** 进程级 Application，最可靠的 Context 来源。 */
    private static Object currentApplication() {
        try {
            Class<?> activityThread = Class.forName(
                    "android.app.ActivityThread", false, MainHook.class.getClassLoader());
            return XposedHelpers.callStaticMethod(activityThread, "currentApplication");
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** vf 里同名字段很多，按字段类型找 android.content.Context。 */
    private static Object findContextField(Object obj) {
        try {
            Class<?> contextClass = Class.forName("android.content.Context");
            for (java.lang.reflect.Field field : obj.getClass().getDeclaredFields()) {
                if (contextClass.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    return field.get(obj);
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void disableLater(final Object context, final ClassLoader cl, final long delayMs) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException ignored) {
                }
                disableSafeVolume(context, cl);
            }
        }, "NoSafeVolume-disable");
        t.setDaemon(true);
        t.start();
    }

    /** 复用桌面自己“确定”按钮的逻辑：关闭安全音量并让被挂起的音量立即生效。 */
    private static void disableSafeVolume(Object context, ClassLoader cl) {
        try {
            Class<?> contextClass = Class.forName("android.content.Context");
            if (context == null || !contextClass.isInstance(context)) {
                XposedBridge.log(TAG + "disableSafeMediaVolume: bad Context " + context);
                return;
            }
            Class<?> audioManagerEx = XposedHelpers.findClass(CLASS_AUDIO_MANAGER_EX, cl);
            Object instance = XposedHelpers.callStaticMethod(audioManagerEx, "getInstance", context);
            XposedHelpers.callMethod(instance, "disableSafeMediaVolume");
            XposedBridge.log(TAG + "disableSafeMediaVolume() called");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "disableSafeMediaVolume failed: " + t);
        }
    }
}
