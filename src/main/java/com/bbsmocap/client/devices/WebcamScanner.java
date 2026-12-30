package com.bbsmocap.client.devices;

import com.bbsmocap.common.devices.MocapDevice;
import com.bbsmocap.common.devices.MocapDeviceManager;
import org.opencv.videoio.VideoCapture;
import org.opencv.videoio.Videoio;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Automatically detects built-in webcams, USB webcams, and other compatible
 * video capture devices on plug/unplug without disturbing currently streaming cameras.
 */
public class WebcamScanner {

    private static final int MAX_INDEX = 6;
    private static final long SCAN_INTERVAL_MS = 4500L;

    private static final String DSHOW_ENUM_PS =
        "$code = @'\n"
        + "using System;\n"
        + "using System.Collections.Generic;\n"
        + "using System.Runtime.InteropServices;\n"
        + "using System.Runtime.InteropServices.ComTypes;\n"
        + "public class BbsDShowEnum {\n"
        + "    [ComImport, Guid(\"62BE5D10-60EB-11d0-BD3B-00A0C911CE86\")] class SysDevEnum {}\n"
        + "    [ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid(\"29840822-5B84-11D0-BD3B-00A0C911CE86\")]\n"
        + "    interface ICreateDevEnum { [PreserveSig] int CreateClassEnumerator(ref Guid t, out IEnumMoniker e, int f); }\n"
        + "    [ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid(\"55272A00-42CB-11CE-8135-00AA004BB851\")]\n"
        + "    interface IPropertyBag { [PreserveSig] int Read([MarshalAs(UnmanagedType.LPWStr)] string n, ref object v, IntPtr l); int Write(string a, ref object b); }\n"
        + "    public static List<string> ListVideo() {\n"
        + "        var list = new List<string>();\n"
        + "        var cat = new Guid(\"860BB310-5D01-11D0-BD3B-00A0C911CE86\");\n"
        + "        var devEnum = (ICreateDevEnum)new SysDevEnum();\n"
        + "        IEnumMoniker enumM;\n"
        + "        if (devEnum.CreateClassEnumerator(ref cat, out enumM, 0) != 0 || enumM == null) return list;\n"
        + "        IMoniker[] m = new IMoniker[1];\n"
        + "        var bagId = new Guid(\"55272A00-42CB-11CE-8135-00AA004BB851\");\n"
        + "        while (enumM.Next(1, m, IntPtr.Zero) == 0 && m[0] != null) {\n"
        + "            object bagObj = null;\n"
        + "            try {\n"
        + "                m[0].BindToStorage(null, null, ref bagId, out bagObj);\n"
        + "                object val = \"\";\n"
        + "                if (((IPropertyBag)bagObj).Read(\"FriendlyName\", ref val, IntPtr.Zero) == 0 && val != null) list.Add(val.ToString());\n"
        + "            } catch {} finally {\n"
        + "                if (bagObj != null) Marshal.ReleaseComObject(bagObj);\n"
        + "                Marshal.ReleaseComObject(m[0]);\n"
        + "            }\n"
        + "        }\n"
        + "        Marshal.ReleaseComObject(enumM);\n"
        + "        Marshal.ReleaseComObject(devEnum);\n"
        + "        return list;\n"
        + "    }\n"
        + "}\n"
        + "'@\n"
        + "Add-Type -TypeDefinition $code\n"
        + "[BbsDShowEnum]::ListVideo()\n";

    private static WebcamScanner instance;

    private volatile Thread thread;
    private volatile boolean running;
    private int lastPresentMask = -1;
    private List<String> cachedOsNames = Collections.emptyList();

    public static synchronized WebcamScanner getInstance() {
        if (instance == null) {
            instance = new WebcamScanner();
        }
        return instance;
    }

    public synchronized void start() {
        if (this.thread != null && this.thread.isAlive()) {
            return;
        }

        this.running = true;
        this.thread = new Thread(this::loop, "bbsmocap-video-scanner");
        this.thread.setDaemon(true);
        this.thread.start();
    }

    public void stop() {
        this.running = false;
        if (this.thread != null) {
            this.thread.interrupt();
        }
    }

    public void scanNow() {
        if (OpenCVNativeLoader.load()) {
            this.scan(true);
        }
    }

    /** Also true just after a disconnect, while the camera is still being released. */
    static boolean isInUse(MocapDevice device) {
        return device != null && (device.isConnected()
            || device.getStatus() == MocapDevice.DeviceStatus.CONNECTING
            || device instanceof VideoCaptureDeviceBase video && video.isWorkerAlive());
    }

    private void loop() {
        // Loaded here: extracting the natives takes seconds and must not freeze the game start
        if (!OpenCVNativeLoader.load()) {
            return;
        }
        while (this.running) {
            try {
                this.scan(false);
            } catch (Exception ignored) {
            }

            try {
                Thread.sleep(SCAN_INTERVAL_MS);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private synchronized void scan(boolean forceNameQuery) {
        MocapDeviceManager manager = MocapDeviceManager.getInstance();
        boolean[] presentArr = new boolean[MAX_INDEX];
        boolean[] connectedArr = new boolean[MAX_INDEX];
        int presentMask = 0;

        for (int i = 0; i < MAX_INDEX; i++) {
            String id = "video_" + i;
            MocapDevice existing = manager.getDevice(id);
            boolean connected = isInUse(existing);
            boolean present = connected || isCameraPresent(i);
            connectedArr[i] = connected;
            presentArr[i] = present;
            if (present) {
                presentMask |= (1 << i);
            }
        }

        if (forceNameQuery || presentMask != this.lastPresentMask) {
            this.lastPresentMask = presentMask;
            if (presentMask != 0) {
                this.cachedOsNames = queryOsVideoDeviceNames();
            } else {
                this.cachedOsNames = Collections.emptyList();
            }
        }

        List<String> osCameraNames = this.cachedOsNames;
        for (int i = 0; i < MAX_INDEX; i++) {
            String id = "video_" + i;
            MocapDevice existing = manager.getDevice(id);
            boolean connected = connectedArr[i];
            boolean present = presentArr[i];

            if (present) {
                String friendly = i < osCameraNames.size() ? osCameraNames.get(i) : ("Camera " + i);
                MocapDevice.DeviceCategory category = classifyCategory(friendly, i);
                if (existing == null) {
                    manager.registerDevice(new WebcamMocapDevice(i, friendly, category));
                } else if (!connected && (!friendly.equals(existing.getDeviceName()) || category != existing.getCategory())) {
                    boolean wasActive = manager.getActiveDevice() == existing;
                    manager.unregisterDevice(id);
                    WebcamMocapDevice replacement = new WebcamMocapDevice(i, friendly, category);
                    manager.registerDevice(replacement);
                    if (wasActive) {
                        manager.setActiveDevice(replacement);
                    }
                }
            } else if (existing != null && !connected) {
                manager.unregisterDevice(id);
            }
        }
    }

    private static MocapDevice.DeviceCategory classifyCategory(String name, int index) {
        String lower = name.toLowerCase();
        if (lower.contains("capture") || lower.contains("obs") || lower.contains("virtual")
            || lower.contains("hdmi") || lower.contains("ndi") || lower.contains("elgato")
            || lower.contains("decklink") || lower.contains("avermedia"))
        {
            return MocapDevice.DeviceCategory.OTHER_USB;
        }
        return index <= 3 ? MocapDevice.DeviceCategory.WEBCAM : MocapDevice.DeviceCategory.OTHER_USB;
    }

    private static boolean isCameraPresent(int index) {
        String os = System.getProperty("os.name", "").toLowerCase();
        VideoCapture capture = os.contains("win")
            ? new VideoCapture(index, Videoio.CAP_DSHOW)
            : new VideoCapture(index);
        if (!capture.isOpened() && os.contains("win")) {
            capture.release();
            capture = new VideoCapture(index, Videoio.CAP_MSMF);
        }
        boolean opened = capture.isOpened();
        capture.release();
        return opened;
    }

    private static List<String> queryOsVideoDeviceNames() {
        List<String> names = new ArrayList<>();
        String os = System.getProperty("os.name", "").toLowerCase();

        if (os.contains("linux")) {
            return readLinuxDeviceNames(Path.of("/sys/class/video4linux"));
        }

        if (os.contains("win")) {
            List<String> directShowNames = runPowerShellEncoded(DSHOW_ENUM_PS);
            if (!directShowNames.isEmpty()) {
                return directShowNames;
            }
            // Fallback to Windows Camera PnP devices only (never PNPClass='Image' printers/scanners)
            return runPowerShellEncoded(
                "Get-CimInstance Win32_PnPEntity | Where-Object { ($_.PNPClass -eq 'Camera' -or $_.Service -in @('usbvideo','ksthunk')) -and $_.Status -eq 'OK' } | Select-Object -ExpandProperty Name"
            );
        }
        return names;
    }

    /** Names are looked up by camera index, so a missing /dev/videoN must keep its place in the list. */
    static List<String> readLinuxDeviceNames(Path sysDir) {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < MAX_INDEX; i++) {
            String name = "Camera " + i;
            try {
                name = Files.readString(sysDir.resolve("video" + i).resolve("name"), StandardCharsets.UTF_8).trim();
            } catch (Exception ignored) {
            }
            names.add(name);
        }
        return names;
    }

    private static List<String> runPowerShellEncoded(String script) {
        List<String> names = new ArrayList<>();
        Process proc = null;
        try {
            String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
            proc = new ProcessBuilder(
                "powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded
            ).redirectError(ProcessBuilder.Redirect.DISCARD).start();

            try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    String trimmed = line.trim();
                    if (!trimmed.isEmpty() && !isExcludedNonVideoDevice(trimmed)) {
                        names.add(trimmed);
                    }
                }
            }
            proc.waitFor(4000L, TimeUnit.MILLISECONDS);
        } catch (Exception ignored) {
        } finally {
            if (proc != null) {
                proc.destroyForcibly();
            }
        }
        return names;
    }

    private static boolean isExcludedNonVideoDevice(String name) {
        String lower = name.toLowerCase();
        return lower.contains("printer")
            || lower.contains("imprimante")
            || lower.contains("scanner")
            || lower.contains("wsdscan")
            || lower.contains("twain")
            || lower.contains("wia ")
            || lower.contains("fax")
            || lower.contains("dcp-")
            || lower.contains("mfc-");
    }
}
