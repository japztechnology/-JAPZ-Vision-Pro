"""Optional official Hikvision HCNetSDK runtime. No vendor DLL is redistributed."""
import ctypes as C
import os
from pathlib import Path
from onvif_local import local_ip

# Documented NET_DVR_DEVICEINFO_V30 prefix. Reserve extra trailing space for
# SDK revisions; only the documented channel-count and model fields are read.
class DeviceInfo(C.Structure):
    _fields_=[("serial",C.c_ubyte*48),("alarm_in",C.c_ubyte),("alarm_out",C.c_ubyte),
      ("disks",C.c_ubyte),("type",C.c_ubyte),("analog",C.c_ubyte),("analog_start",C.c_ubyte),
      ("audio",C.c_ubyte),("ip_low",C.c_ubyte),("zero",C.c_ubyte),("main_proto",C.c_ubyte),
      ("sub_proto",C.c_ubyte),("support",C.c_ubyte),("support1",C.c_ubyte),("support2",C.c_ubyte),
      ("model",C.c_uint16),("support3",C.c_ubyte),("multi",C.c_ubyte),("digital_start",C.c_ubyte),
      ("talk_start",C.c_ubyte),("ip_high",C.c_ubyte),("remaining",C.c_ubyte*192)]
class SDKError(Exception):
    pass
def channel_counts(info):
    return int(info.analog),int(info.ip_low)+256*int(info.ip_high)
def login(folder,ip,port,username,password):
    if os.name!="nt":raise SDKError("Hikvision SDK requires Windows.")
    if not local_ip(ip) or not 1<=port<=65535 or not username or not password:raise SDKError("Invalid device settings.")
    root=Path(folder).resolve();dll=root/"HCNetSDK.dll"
    if not dll.is_file():raise SDKError("HCNetSDK.dll not found. Select the official SDK library folder.")
    # Explicitly selected SDK folder only. Never download or load DLLs automatically.
    try:
        with os.add_dll_directory(str(root)):
            sdk=C.WinDLL(str(dll),winmode=0x1100)
            def bind(name,args,result):
                fn=getattr(sdk,name);fn.argtypes=args;fn.restype=result;return fn
            init=bind("NET_DVR_Init",[],C.c_int32)
            cleanup=bind("NET_DVR_Cleanup",[],C.c_int32)
            error=bind("NET_DVR_GetLastError",[],C.c_uint32)
            connect=bind("NET_DVR_SetConnectTime",[C.c_uint32,C.c_uint32],C.c_int32)
            logon=bind("NET_DVR_Login_V30",[C.c_char_p,C.c_uint16,C.c_char_p,C.c_char_p,C.POINTER(DeviceInfo)],C.c_int32)
            logout=bind("NET_DVR_Logout",[C.c_int32],C.c_int32)
            if not init():raise SDKError("SDK initialization failed (code "+str(error())+").")
            try:
                connect(5000,1);info=DeviceInfo()
                session=logon(ip.encode("ascii"),port,username.encode("utf-8"),password.encode("utf-8"),C.byref(info))
                if session<0:
                    code=error();hint={1:"Check username/password; avoid repeated attempts.",7:"Check device port and network route.",10:"Device response timed out.",52:"Recorder login limit reached."}.get(code,"Check recorder compatibility and account permissions.")
                    raise SDKError("SDK login failed (code "+str(code)+"). "+hint)
                try:
                    analog,digital=channel_counts(info)
                    return {"analog":analog,"digital":digital,"model":int(info.model)}
                finally:logout(session)
            finally:cleanup()
    except (OSError,AttributeError) as exc:
        raise SDKError("Cannot load official SDK. Use the Windows 64-bit package with all companion libraries.") from exc
