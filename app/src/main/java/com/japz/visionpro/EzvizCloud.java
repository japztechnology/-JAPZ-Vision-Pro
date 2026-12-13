package com.japz.visionpro;

import android.app.Application;
import android.os.Handler;
import android.view.SurfaceHolder;
import java.lang.reflect.Method;
import java.lang.reflect.InvocationTargetException;

/** Optional official EZVIZ SDK adapter. No undocumented cloud endpoint or embedded secret. */
final class EzvizCloud {
    private final Object sdk;
    private Object player;
    private volatile boolean closed;
    static boolean configured(){return !BuildConfig.EZVIZ_APP_KEY.isEmpty()&&!BuildConfig.EZVIZ_API_URL.isEmpty()&&!BuildConfig.EZVIZ_AUTH_URL.isEmpty();}
    EzvizCloud(Application app)throws Exception{
        if(!configured())throw new IllegalStateException("Developer configuration required");
        Class<?> type=Class.forName("com.videogo.openapi.EZGlobalSDK");
        Object ok;
        // Overseas SDK releases expose either the two-argument init or the legacy
        // three-argument variant. Only use the fallback if the method is absent.
        try{ok=type.getMethod("initLib",Application.class,String.class).invoke(null,app,BuildConfig.EZVIZ_APP_KEY);}
        catch(NoSuchMethodException e){ok=type.getMethod("initLib",Application.class,String.class,String.class).invoke(null,app,BuildConfig.EZVIZ_APP_KEY,(Object)null);}
        if(Boolean.FALSE.equals(ok))throw new IllegalStateException("SDK initialization rejected");
        type.getMethod("showSDKLog",boolean.class).invoke(null,false);
        sdk=type.getMethod("getInstance").invoke(null);
        if(sdk==null)throw new IllegalStateException("SDK unavailable");
        call(sdk,"setServerUrl",new Class<?>[]{String.class,String.class},BuildConfig.EZVIZ_API_URL,BuildConfig.EZVIZ_AUTH_URL);
        // Cloud relay is supported by the SDK; let the provider choose the supported streaming route.
        try{type.getMethod("enableP2P",boolean.class).invoke(null,true);}catch(NoSuchMethodException ignored){}
    }
    private static Object call(Object target,String name,Class<?>[] types,Object... args)throws Exception{
        return target.getClass().getMethod(name,types).invoke(target,args);
    }
    private void check(){if(closed)throw new IllegalStateException("Cloud session closed");}
    synchronized void authorize(String token)throws Exception{
        check();call(sdk,"setAccessToken",new Class<?>[]{String.class},token);
    }
    synchronized String probe(String serial)throws Exception{
        check();Object result=call(sdk,"probeDeviceInfo",new Class<?>[]{String.class},serial);
        return result==null?"No cloud device information returned.":"EZVIZ returned device information. Add only if you own or have permission to manage this device.";
    }
    synchronized boolean add(String serial,String code)throws Exception{
        check();return Boolean.TRUE.equals(call(sdk,"addDevice",new Class<?>[]{String.class,String.class},serial,code));
    }
    synchronized void stopPlayback(){stop();}
    synchronized void play(String serial,int channel,String code,SurfaceHolder holder,Handler handler)throws Exception{
        check();stop();
        player=call(sdk,"createPlayer",new Class<?>[]{String.class,int.class},serial,channel);
        if(player==null)throw new IllegalStateException("No player");
        call(player,"setHandler",new Class<?>[]{Handler.class},handler);
        call(player,"setSurfaceHold",new Class<?>[]{SurfaceHolder.class},holder);
        if(!code.isEmpty())call(player,"setPlayVerifyCode",new Class<?>[]{String.class},code);
        Object started=call(player,"startRealPlay",new Class<?>[0]);if(Boolean.FALSE.equals(started))throw new IllegalStateException("Preview rejected");
    }
    private void stop(){
        if(player!=null){
            Object old=player;player=null;
            try{call(old,"stopRealPlay",new Class<?>[0]);}catch(Exception ignored){}
            try{call(old,"release",new Class<?>[0]);}catch(NoSuchMethodException absent){
                try{call(sdk,"releasePlayer",new Class<?>[]{Class.forName("com.videogo.openapi.EZPlayer")},old);}catch(Exception ignored){}
            }catch(Exception ignored){}
        }
    }
    synchronized void close(){
        if(closed)return;closed=true;
        // Complete session cleanup before a new adapter initializes the shared SDK.
        // A delayed cleanup must not clear the next recorder's authorization.
        stop();try{call(sdk,"setAccessToken",new Class<?>[]{String.class},(Object)null);}catch(Exception ignored){}
    }
    static int playErrorCode(Object error){
        if(error==null)return -1;
        try{return ((Number)error.getClass().getField("errorCode").get(error)).intValue();}catch(Exception ignored){}
        try{return ((Number)error.getClass().getMethod("getErrorCode").invoke(error)).intValue();}catch(Exception ignored){return -1;}
    }
    static String safeError(Throwable ex){
        Throwable t=ex instanceof InvocationTargetException&&ex.getCause()!=null?ex.getCause():ex;
        try{
            int code=((Number)t.getClass().getMethod("getErrorCode").invoke(t)).intValue();
            if(code==120020||code==120029)return "Already added to the authorized account. Try live preview if online.";
            if(code==120022||code==120024)return "Device belongs to another account. Request sharing from its owner in the official app. Do not unbind.";
            return "EZVIZ rejected request (code "+code+"). Check device authorization and compatibility.";
        }catch(Exception ignored){return "Cloud request failed. Check SDK configuration, network and authorized access token.";}
    }
}
