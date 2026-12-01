package com.winlator.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.PointF;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.util.SparseArray;
import android.util.SparseBooleanArray;

import androidx.compose.ui.input.pointer.PointerIcon;
import androidx.core.graphics.ColorUtils;

import app.gamenative.R;
import app.gamenative.data.GyroSettings;
import com.winlator.inputcontrols.Binding;
import com.winlator.inputcontrols.BindingCombo;
import com.winlator.inputcontrols.ControlElement;
import com.winlator.inputcontrols.ControlsProfile;
import com.winlator.inputcontrols.ExternalController;
import com.winlator.inputcontrols.ExternalControllerBinding;
import com.winlator.inputcontrols.GamepadState;
import com.winlator.math.Mathf;
import com.winlator.winhandler.MouseEventFlags;
import com.winlator.winhandler.WinHandler;
import com.winlator.xserver.Pointer;
import com.winlator.xserver.XServer;

import java.io.IOException;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Timer;
import java.util.TimerTask;

public class InputControlsView extends View {
    public static final float DEFAULT_OVERLAY_OPACITY = 0.4f;
    // Games read the gamepad once a frame, so a tap shorter than about two frames can come and go unseen.
    public static final int GAMEPAD_MIN_PRESS_MS = 80;
    // A chord's shoulder or trigger goes down this long before its other buttons, so the game already sees it held
    // when they arrive (WoW otherwise reads LT+A as a plain A).
    public static final int GAMEPAD_MODIFIER_LEAD_MS = 50;
    private boolean editMode = false;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final ColorFilter colorFilter = new PorterDuffColorFilter(0xffffffff, PorterDuff.Mode.SRC_IN);
    private final Point cursor = new Point();
    private boolean readyToDraw = false;
    private boolean moveCursor = false;
    // Timing for gamepad presses: when each button went down, releases held back until it has been down
    // GAMEPAD_MIN_PRESS_MS, and chords pressed in two steps. Main thread only; the handler runs only these steps.
    private final Handler gamepadTimingHandler = new Handler(Looper.getMainLooper());
    private final Map<Binding, Long> gamepadPressTimes = new EnumMap<>(Binding.class);
    private final Map<Binding, Runnable> pendingGamepadReleases = new EnumMap<>(Binding.class);
    private final Map<BindingCombo, GamepadChord> activeGamepadChords = new IdentityHashMap<>();

    /** A combo of a gamepad shoulder or trigger with other gamepad buttons, pressed in two steps. */
    private static final class GamepadChord {
        boolean buttonsDown;
        boolean released;
    }
    private int snappingSize;
    private float offsetX;
    private float offsetY;
    private ControlElement selectedElement;
    private ControlsProfile profile;
    // Retained while the overlay controls are hidden so gyro can keep targeting the active gamepad.
    private ControlsProfile gyroProfile;
    private float overlayOpacity = DEFAULT_OVERLAY_OPACITY;
    private TouchpadView touchpadView;
    private XServer xServer;
    private final Bitmap[] icons = new Bitmap[40];
    private Timer mouseMoveTimer;
    private final PointF mouseMoveOffset = new PointF();
    private boolean showTouchscreenControls = true;

    // Pointers whose DOWN event was delivered to TouchpadView's normal gesture system.
    private final SparseBooleanArray touchpadPointers = new SparseBooleanArray();
    // How far a touch on a stick may drift and still count as a tap.
    private final int lookThroughTouchSlop;

    // This fork is played on WoW's keyboard-and-mouse interface by touch. Of a controls profile only the sticks are
    // shown and take touches, a short row of buttons of its own sits at the top, and every touch outside a stick or
    // button is the mouse.

    // With the PC interface, a quick tap on a stick is a key of its own, since the buttons that would do it are hidden:
    // Space (WoW's jump) on the right stick, and backslash on the left one, which has to be bound to Toggle Autorun
    // in WoW's key bindings (WoW's own default for that is Num Lock).
    private static final long STICK_TAP_MAX_MS = 250;
    private static final long STICK_TAP_KEY_HOLD_MS = 80;
    private final SparseArray<StickTap> stickTaps = new SparseArray<>();

    // The pointers holding a stick. While there is one, touch moves are asked for as they arrive (see onTouchEvent).
    private final SparseBooleanArray stickPointers = new SparseBooleanArray();

    /** A touch that went down on a stick and is still a tap: where and when it started. */
    private static final class StickTap {
        final ControlElement stick;
        final float x, y;
        final long time;

        StickTap(ControlElement stick, float x, float y, long time) {
            this.stick = stick;
            this.x = x;
            this.y = y;
            this.time = time;
        }
    }

    private final GyroController gyroController;
    private volatile boolean gyroEnabled;
    private volatile int gyroMode = GyroSettings.MODE_DISABLED;
    private volatile boolean gyroActive;
    private float baseThumbLX;
    private float baseThumbLY;
    private float baseThumbRX;
    private float baseThumbRY;
    private float gyroThumbLX;
    private float gyroThumbLY;
    private float gyroThumbRX;
    private float gyroThumbRY;

    // Callback invoked when the SHOW_KEYBOARD binding is triggered
    private Runnable showKeyboardCallback;
    // Tracks whether SHOW_KEYBOARD is currently held, so the callback fires once per press (rising edge only)
    private boolean showKeyboardPressed;
    private RadialMenuListener radialMenuListener;
    private boolean radialMenuTouchActive;
    private int radialMenuTouchPointerId = MotionEvent.INVALID_POINTER_ID;

    public interface RadialMenuListener {
        void onRadialMenuTouchStart(int pointerId, float x, float y);
        void onRadialMenuTouchMove(int pointerId, float x, float y);
        void onRadialMenuTouchEnd(int pointerId, boolean commit);
        void onRadialMenuButtonStateChanged(boolean isDown);
    }

    @SuppressLint("ResourceType")
    public InputControlsView(Context context) {
        super(context);
        gyroController = new GyroController(context, new GyroController.Listener() {
            @Override
            public void onGyroMouseDelta(int x, int y) {
                updateGyroMouse(x, y);
            }

            @Override
            public void onGyroStick(float x, float y, boolean rightStick) {
                updateGyroStick(rightStick, x, y);
            }

            @Override
            public void onGyroActiveChanged(boolean active) {
                gyroActive = active;
                postInvalidateOnAnimation();
            }
        });
        lookThroughTouchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setClickable(true);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setDefaultFocusHighlightEnabled(false);
        setBackgroundColor(0x00000000);
        setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    public boolean isEditMode() {
        return editMode;
    }

    public void setEditMode(boolean editMode) {
        if (this.editMode != editMode) cancelTouchRouting();
        this.editMode = editMode;
        gyroController.setEditMode(editMode);
        invalidate(); // Trigger redraw to show/hide grid background immediately
    }

    private void cancelTouchRouting() {
        if (radialMenuTouchActive) handleRadialMenuTouchUp(radialMenuTouchPointerId, false);
        if (profile != null) {
            for (ControlElement element : profile.getElements()) element.cancelTouch();
        }
        flushGamepadTiming();
        commitGamepadState();
        if (touchpadView != null) touchpadView.cancelTouchInput();
        touchpadPointers.clear();
        // A finger lifted after this must not count as a tap on a stick it no longer holds.
        stickTaps.clear();
        stickPointers.clear();
    }

    public void setOverlayOpacity(float overlayOpacity) {
        this.overlayOpacity = overlayOpacity;
    }

    public float getOverlayOpacity() {
        return overlayOpacity;
    }

    public int getSnappingSize() {
        return snappingSize;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (profile != null && profile.isElementsLoaded() && oldw > 0 && w != oldw) {
            cancelTouchRouting();
            profile.loadElements(this);
        }
    }

    @Override
    protected synchronized void onDraw(Canvas canvas) {
        int width = getWidth();
        int height = getHeight();

        if (width == 0 || height == 0) {
            readyToDraw = false;
            return;
        }

        snappingSize = width / 100;
        readyToDraw = true;

        if (editMode) {
            drawGrid(canvas);
            drawCursor(canvas);
        }

        if (profile != null) {
            if (!profile.isElementsLoaded()) profile.loadElements(this);
            if (showTouchscreenControls) {
                for (ControlElement element : profile.getElements()) {
                    if (isHiddenBySticksOnly(element)) continue;
                    element.draw(canvas);
                }
            }
        }

        // The fork's own buttons.
        if (!editMode) {
            drawPcButtons(canvas);
        }

        super.onDraw(canvas);
    }

    private void drawGrid(Canvas canvas) {
        canvas.drawColor(0x80000000);
        paint.setStrokeWidth(snappingSize * 0.0625f);

        paint.setAntiAlias(false);
        paint.setColor(0x80303030);

        int width = getMaxWidth();
        int height = getMaxHeight();

        for (int i = 0; i < width; i += snappingSize) {
            canvas.drawLine(i, 0, i, height, paint);
            canvas.drawLine(0, i, width, i, paint);
        }

        float cx = Mathf.roundTo(width * 0.5f, snappingSize);
        float cy = Mathf.roundTo(height * 0.5f, snappingSize);
        paint.setColor(0x99424242);

        for (int i = 0; i < width; i += snappingSize * 2) {
            canvas.drawLine(cx, i, cx, i + snappingSize, paint);
            canvas.drawLine(i, cy, i + snappingSize, cy, paint);
        }

        paint.setAntiAlias(true);
    }

    private void drawCursor(Canvas canvas) {
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeWidth(snappingSize * 0.0625f);
        paint.setColor(0xffc62828);

        paint.setAntiAlias(false);
        canvas.drawLine(0, cursor.y, getMaxWidth(), cursor.y, paint);
        canvas.drawLine(cursor.x, 0, cursor.x, getMaxHeight(), paint);

        paint.setAntiAlias(true);
    }

    public synchronized boolean addElement() {
        if (editMode && profile != null) {
            ControlElement element = new ControlElement(this);
            // Calculate center position, snapped to grid
            int centerX = (int)Mathf.roundTo(getMaxWidth() * 0.5f, snappingSize);
            int centerY = (int)Mathf.roundTo(getMaxHeight() * 0.5f, snappingSize);
            element.setX(centerX);
            element.setY(centerY);
            profile.addElement(element);
            profile.save();
            selectElement(element);
            return true;
        }
        else return false;
    }

    public synchronized boolean removeElement() {
        if (editMode && selectedElement != null && profile != null) {
            profile.removeElement(selectedElement);
            selectedElement = null;
            profile.save();
            invalidate();
            return true;
        }
        else return false;
    }

    public ControlElement getSelectedElement() {
        return selectedElement;
    }

    private synchronized void deselectAllElements() {
        selectedElement = null;
        if (profile != null) {
            for (ControlElement element : profile.getElements()) element.setSelected(false);
        }
    }

    private void selectElement(ControlElement element) {
        deselectAllElements();
        if (element != null) {
            selectedElement = element;
            selectedElement.setSelected(true);
        }
        invalidate();
    }

    public synchronized ControlsProfile getProfile() {
        return profile;
    }

    public void setProfile(ControlsProfile profile) {
        setProfileInternal(profile, false);
    }

    /** Replaces the active profile without making hidden on-screen controls visible again. */
    public void setProfilePreservingOverlayVisibility(ControlsProfile profile) {
        setProfileInternal(profile, true);
    }

    private void setProfileInternal(ControlsProfile profile, boolean preserveOverlayVisibility) {
        cancelTouchRouting();

        final boolean profileChanged;
        final boolean overlayProfileVisible;
        synchronized (this) {
            profileChanged = this.gyroProfile != profile;
            overlayProfileVisible = this.profile != null;
        }

        // Gyro callbacks acquire this view's monitor, so stop them before taking it below.
        if (profileChanged) {
            gyroController.setHasProfile(false);
            gyroController.clearModifierSources();
        }

        synchronized (this) {
            if (profileChanged) resetThumbContributions();
            if (profile != null) {
                this.profile = preserveOverlayVisibility && !overlayProfileVisible ? null : profile;
                this.gyroProfile = profile;
                GamepadState state = profile.getGamepadState();
                baseThumbLX = Mathf.clamp(state.thumbLX - gyroThumbLX, -1f, 1f);
                baseThumbLY = Mathf.clamp(state.thumbLY - gyroThumbLY, -1f, 1f);
                baseThumbRX = Mathf.clamp(state.thumbRX - gyroThumbRX, -1f, 1f);
                baseThumbRY = Mathf.clamp(state.thumbRY - gyroThumbRY, -1f, 1f);
                deselectAllElements();
            }
            else {
                this.profile = null;
                this.gyroProfile = null;
            }
        }

        onControlsProfileContentChanged(profileChanged);
        gyroController.setHasProfile(profile != null);
    }

    /** Hides the controls profile from drawing without disabling per-game gyro input. */
    public void hideProfileForOverlay() {
        cancelTouchRouting();
        synchronized (this) {
            this.profile = null;
        }
    }

    /** Re-evaluates latched gyro activation after the active profile is edited in place. */
    public void onControlsProfileContentChanged(boolean profileContentReplaced) {
        final ControlsProfile currentProfile;
        synchronized (this) {
            currentProfile = gyroProfile;
        }
        if (profileContentReplaced || !GyroBindingInspector.hasModifierBinding(currentProfile)) {
            gyroController.resetActivationState();
        }
    }

    public boolean isShowTouchscreenControls() {
        return showTouchscreenControls;
    }

    public void setShowTouchscreenControls(boolean showTouchscreenControls) {
        this.showTouchscreenControls = showTouchscreenControls;
    }

    public boolean isGyroAvailable() {
        return gyroController.isAvailable();
    }

    public boolean isGyroTiltAvailable() {
        return gyroController.isTiltAvailable();
    }

    public boolean isGyroActive() {
        return gyroActive;
    }

    public boolean isGyroEnabled() {
        return gyroEnabled;
    }

    public synchronized boolean hasGyroControlAssigned(int activationMode) {
        ControlsProfile profile = gyroProfile;
        if (profile != null && !profile.isElementsLoaded() && getWidth() > 0 && getHeight() > 0) {
            profile.loadElements(this);
        }
        return GyroBindingInspector.hasUsableBinding(profile, activationMode);
    }

    public void setGyroSettings(GyroSettings settings) {
        if (settings == null) return;
        GyroSettings normalized = settings.normalized();
        gyroMode = normalized.getMode();
        gyroEnabled = gyroMode != GyroSettings.MODE_DISABLED;
        gyroController.setSettings(normalized);
    }

    public void setGyroModifierPressed(Object source, boolean pressed) {
        if (source != null) gyroController.setModifierPressed(source, pressed);
    }

    public void setGyroOverlaySuppressed(boolean suppressed) {
        gyroController.setOverlaySuppressed(suppressed);
    }

    public void setGyroGameplayActive(boolean active) {
        gyroController.setGameplayActive(active);
    }

    public void setGyroForeground(boolean foreground) {
        gyroController.setForeground(foreground);
    }

    public int getPrimaryColor() {
        return Color.argb((int)(overlayOpacity * 255), 255, 255, 255);
    }

    public int getSecondaryColor() {
        return Color.argb((int)(overlayOpacity * 255), 2, 119, 189);
    }

    private synchronized ControlElement intersectElement(float x, float y) {
        if (profile != null) {
            for (ControlElement element : profile.getElements()) {
                if (element.containsPoint(x, y)) return element;
            }
        }
        return null;
    }

    public Paint getPaint() {
        return paint;
    }

    public Path getPath() {
        return path;
    }

    public ColorFilter getColorFilter() {
        return colorFilter;
    }

    public TouchpadView getTouchpadView() {
        return touchpadView;
    }

    public void setTouchpadView(TouchpadView touchpadView) {
        this.touchpadView = touchpadView;
    }

    public XServer getXServer() {
        return xServer;
    }

    public void setXServer(XServer xServer) {
        this.xServer = xServer;
        createMouseMoveTimer();
    }

    public int getMaxWidth() {
        return (int)Mathf.roundTo(getWidth(), snappingSize);
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelTouchRouting();
        gyroController.onDetachedFromWindow();
        if (mouseMoveTimer != null) {
            mouseMoveTimer.cancel();
            // A cancelled Timer can't be rescheduled: clear it, so a later reattach (e.g. the layout rebuilt after a
            // fold or rotation) creates a new one and mouse-move bindings keep working.
            mouseMoveTimer = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        gyroController.onAttachedToWindow();
    }

    public int getMaxHeight() {
        return (int)Mathf.roundTo(getHeight(), snappingSize);
    }

    private void createMouseMoveTimer() {
        if (profile != null && mouseMoveTimer == null) {
            final float cursorSpeed = profile.getCursorSpeed();
            mouseMoveTimer = new Timer();
            mouseMoveTimer.schedule(new TimerTask() {
                @Override
                public void run() {
                    xServer.injectPointerMoveDelta((int)(mouseMoveOffset.x * 10 * cursorSpeed), (int)(mouseMoveOffset.y * 10 * cursorSpeed));
                }
            }, 0, 1000 / 60);
        }
    }

    private void processJoystickInput(ExternalController controller) {
        ExternalControllerBinding controllerBinding;
        final int[] axes = {MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ, MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y};
        final float[] values = {controller.state.thumbLX, controller.state.thumbLY, controller.state.thumbRX, controller.state.thumbRY, controller.state.getDPadX(), controller.state.getDPadY()};

        for (byte i = 0; i < axes.length; i++) {
            if (Math.abs(values[i]) > ControlElement.STICK_DEAD_ZONE) {
                controllerBinding = controller.getControllerBinding(ExternalControllerBinding.getKeyCodeForAxis(axes[i], Mathf.sign(values[i])));
                if (controllerBinding != null) handleInputEvent(controllerBinding.getBindingCombo(), true, values[i]);
            }
            else {
                controllerBinding = controller.getControllerBinding(ExternalControllerBinding.getKeyCodeForAxis(axes[i], (byte) 1));
                if (controllerBinding != null) handleInputEvent(controllerBinding.getBindingCombo(), false, values[i]);
                controllerBinding = controller.getControllerBinding(ExternalControllerBinding.getKeyCodeForAxis(axes[i], (byte)-1));
                if (controllerBinding != null) handleInputEvent(controllerBinding.getBindingCombo(), false, values[i]);
            }
        }
    }

    public void setShowKeyboardCallback(Runnable callback) {
        this.showKeyboardCallback = callback;
    }

    public void setRadialMenuListener(RadialMenuListener listener) {
        this.radialMenuListener = listener;
    }

    public void triggerShowKeyboard() {
        if (showKeyboardCallback != null) showKeyboardCallback.run();
    }

    public void handleRadialMenuTouchDown(int pointerId, float x, float y) {
        radialMenuTouchActive = true;
        radialMenuTouchPointerId = pointerId;
        if (radialMenuListener != null) radialMenuListener.onRadialMenuTouchStart(pointerId, x, y);
    }

    public void handleRadialMenuTouchMove(int pointerId, float x, float y) {
        if (radialMenuTouchActive && pointerId == radialMenuTouchPointerId && radialMenuListener != null) {
            radialMenuListener.onRadialMenuTouchMove(pointerId, x, y);
        }
    }

    public void handleRadialMenuTouchUp(int pointerId, boolean commit) {
        if (!radialMenuTouchActive) return;
        if (radialMenuTouchPointerId != MotionEvent.INVALID_POINTER_ID && pointerId != radialMenuTouchPointerId) return;
        int finishedPointerId = radialMenuTouchPointerId;
        radialMenuTouchActive = false;
        radialMenuTouchPointerId = MotionEvent.INVALID_POINTER_ID;
        if (radialMenuListener != null) radialMenuListener.onRadialMenuTouchEnd(finishedPointerId, commit);
    }

    /** Everything in a profile but its sticks is hidden in play. The editor still shows every element. */
    private boolean isHiddenBySticksOnly(ControlElement element) {
        return !editMode && element.getType() != ControlElement.Type.STICK;
    }

    private void commitGamepadState() {
        if (xServer == null || profile == null) return;
        WinHandler winHandler = xServer.getWinHandler();
        if (winHandler != null) {
            GamepadState state = profile.getGamepadState();
            winHandler.sendGamepadState();
            winHandler.sendVirtualGamepadState(state);
        }
    }

    /** Presses the key a tap on this stick stands for, held long enough for WoW to register it. */
    private void pressStickTapKey(ControlElement stick) {
        Binding first = stick.getBindingAt(0);
        final Binding key;
        if (first == Binding.GAMEPAD_RIGHT_THUMB_UP) key = Binding.KEY_SPACE;
        else if (first == Binding.GAMEPAD_LEFT_THUMB_UP) key = Binding.KEY_BACKSLASH;
        else return;
        handleInputEvent(key, true);
        postDelayed(() -> handleInputEvent(key, false), STICK_TAP_KEY_HOLD_MS);
    }

    /**
     * The PC interface's own buttons, in a row at the top centre: the Android keyboard, which would otherwise take a
     * trip through the quick menu every time, and the keys worth a tap of their own (M is WoW's world map).
     */
    private static final Binding[] PC_BUTTONS = {Binding.SHOW_KEYBOARD, Binding.KEY_M};
    private static final int[] PC_BUTTON_LABELS = {app.gamenative.R.string.keyboard, app.gamenative.R.string.pc_interface_map};

    private android.graphics.RectF getPcButtonRect(int index) {
        float width = snappingSize * 9;
        float gap = snappingSize;
        float left = getWidth() / 2f - (PC_BUTTONS.length * width + (PC_BUTTONS.length - 1) * gap) / 2f + index * (width + gap);
        return new android.graphics.RectF(left, snappingSize * 0.5f, left + width, snappingSize * 4.5f);
    }

    /** The PC interface button at this point, as an index into PC_BUTTONS, or -1. */
    private int pcButtonAt(float x, float y) {
        for (int i = 0; i < PC_BUTTONS.length; i++) {
            if (getPcButtonRect(i).contains(x, y)) return i;
        }
        return -1;
    }

    private void pressPcButton(int index) {
        final Binding binding = PC_BUTTONS[index];
        handleInputEvent(binding, true);
        postDelayed(() -> handleInputEvent(binding, false), STICK_TAP_KEY_HOLD_MS);
    }

    private void drawPcButtons(Canvas canvas) {
        float radius = snappingSize * 0.5f;
        int primaryColor = getPrimaryColor();
        for (int i = 0; i < PC_BUTTONS.length; i++) {
            android.graphics.RectF rect = getPcButtonRect(i);

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(ColorUtils.setAlphaComponent(0xFF616161, (int)(overlayOpacity * 200)));
            canvas.drawRoundRect(rect, radius, radius, paint);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(snappingSize * 0.125f);
            paint.setColor(primaryColor);
            canvas.drawRoundRect(rect, radius, radius, paint);

            paint.setStyle(Paint.Style.FILL);
            paint.setTextSize(snappingSize * 1.8f);
            paint.setTextAlign(Paint.Align.CENTER);
            float textY = rect.centerY() - (paint.descent() + paint.ascent()) * 0.5f;
            canvas.drawText(getContext().getString(PC_BUTTON_LABELS[i]), rect.centerX(), textY, paint);
        }
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        if (!editMode && profile != null) {
            ExternalController controller = profile.getController(event.getDeviceId());
            if (controller != null && controller.updateStateFromMotionEvent(event)) {
                ExternalControllerBinding controllerBinding;
                controllerBinding = controller.getControllerBinding(KeyEvent.KEYCODE_BUTTON_L2);
                if (controllerBinding != null) handleInputEvent(controllerBinding.getBindingCombo(), controller.state.isPressed(ExternalController.IDX_BUTTON_L2));

                controllerBinding = controller.getControllerBinding(KeyEvent.KEYCODE_BUTTON_R2);
                if (controllerBinding != null) handleInputEvent(controllerBinding.getBindingCombo(), controller.state.isPressed(ExternalController.IDX_BUTTON_R2));

                processJoystickInput(controller);
                return true;
            }
        }
        return super.onGenericMotionEvent(event);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (editMode && readyToDraw) {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN: {
                    float x = event.getX();
                    float y = event.getY();

                    ControlElement element = intersectElement(x, y);
                    moveCursor = true;
                    if (element != null) {
                        offsetX = x - element.getX();
                        offsetY = y - element.getY();
                        moveCursor = false;
                    }

                    selectElement(element);
                    break;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (selectedElement != null) {
                        selectedElement.setX((int)Mathf.roundTo(event.getX() - offsetX, snappingSize));
                        selectedElement.setY((int)Mathf.roundTo(event.getY() - offsetY, snappingSize));
                        invalidate();
                    }
                    break;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    if (selectedElement != null && profile != null) profile.save();
                    if (moveCursor) cursor.set((int)Mathf.roundTo(event.getX(), snappingSize), (int)Mathf.roundTo(event.getY(), snappingSize));
                    invalidate();
                    break;
                }
            }
        }

        if (!editMode && profile != null) {
            int actionIndex = event.getActionIndex();
            int pointerId = event.getPointerId(actionIndex);
            int actionMasked = event.getActionMasked();
            boolean handled = false;
            // While a stick is held, its moves reach the game as they arrive. Android otherwise hands touch moves over
            // once per display frame, and at a low frame cap the display can be running at 30 Hz. Asked for on every
            // event: the request lasts for the gesture, but isn't taken from a second finger's down.
            if (stickPointers.size() > 0) requestUnbufferedDispatch(event);

            switch (actionMasked) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_POINTER_DOWN: {
                    float x = event.getX(actionIndex);
                    float y = event.getY(actionIndex);

                    // The PC interface's own buttons. The touch stops here, so it doesn't also click the game.
                    int pcButton = pcButtonAt(x, y);
                    if (pcButton >= 0) {
                        performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                        pressPcButton(pcButton);
                        break;
                    }

                    touchpadView.setPointerButtonLeftEnabled(true);
                    touchpadView.setPointerButtonRightEnabled(true);
                    for (ControlElement element : profile.getElements()) {
                        if (isHiddenBySticksOnly(element)) continue;
                        if (element.handleTouchDown(pointerId, x, y)) {
                            performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                            handled = true;
                            if (element.getType() == ControlElement.Type.STICK) {
                                stickTaps.put(pointerId, new StickTap(element, x, y, event.getEventTime()));
                                stickPointers.put(pointerId, true);
                                requestUnbufferedDispatch(event);
                            }
                        }
                        if (element.getBindingAt(0) == Binding.MOUSE_LEFT_BUTTON) {
                            touchpadView.setPointerButtonLeftEnabled(false);
                        }
                        if (element.getBindingAt(0) == Binding.MOUSE_RIGHT_BUTTON) {
                            touchpadView.setPointerButtonRightEnabled(false);
                        }
                    }
                    // In tabletop layout the touchpad ends at the fold, and a touch below it that misses the controls
                    // must not reach the game (it would click the game's bottom edge).
                    boolean belowTouchpad = touchpadView.getHeight() > 0 && touchpadView.getHeight() < getHeight()
                            && y >= touchpadView.getHeight();
                    if (!handled && !belowTouchpad) {
                        touchpadPointers.put(pointerId, true);
                        touchpadView.onTouchEvent(event);
                    }
                    break;
                }
                case MotionEvent.ACTION_MOVE: {
                    for (byte i = 0, count = (byte)event.getPointerCount(); i < count; i++) {
                        float x = event.getX(i);
                        float y = event.getY(i);

                        // A stick that's being steered isn't being tapped.
                        StickTap stickTap = stickTaps.get(event.getPointerId(i));
                        if (stickTap != null && Math.hypot(x - stickTap.x, y - stickTap.y) > lookThroughTouchSlop * 2f) {
                            stickTaps.remove(event.getPointerId(i));
                        }

                        handled = false;
                        int pid = event.getPointerId(i);
                        for (ControlElement element : profile.getElements()) {
                            if (element.handleTouchMove(pid, x, y)) handled = true;
                        }
                    }
                    if (touchpadPointers.size() > 0) {
                        touchpadView.onTouchEvent(event);
                    }
                    break;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_POINTER_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (actionMasked == MotionEvent.ACTION_CANCEL) {
                        cancelTouchRouting();
                        handled = true;
                        break;
                    }
                    for (ControlElement element : profile.getElements()) if (element.handleTouchUp(pointerId)) handled = true;
                    // After the stick itself is released: a nudge on the left stick would otherwise cancel the auto-run.
                    stickPointers.delete(pointerId);
                    StickTap stickTap = stickTaps.get(pointerId);
                    if (stickTap != null) {
                        stickTaps.remove(pointerId);
                        if (event.getEventTime() - stickTap.time <= STICK_TAP_MAX_MS) pressStickTapKey(stickTap.stick);
                    }
                    if (touchpadPointers.get(pointerId)) touchpadView.onTouchEvent(event);
                    touchpadPointers.delete(pointerId);
                    break;
            }

            // commit on-screen joystick state
            WinHandler winHandler = xServer != null ? xServer.getWinHandler() : null;
            if (winHandler != null) {
                GamepadState state = profile.getGamepadState();
                winHandler.sendGamepadState();
                winHandler.sendVirtualGamepadState(state);
            }
        }
        return true;
    }

    public boolean onKeyEvent(KeyEvent event) {
        if (profile != null && event.getRepeatCount() == 0) {
            ExternalController controller = profile.getController(event.getDeviceId());
            if (controller != null) {
                ExternalControllerBinding controllerBinding = controller.getControllerBinding(event.getKeyCode());
                if (controllerBinding != null) {
                    int action = event.getAction();
                    if (action == KeyEvent.ACTION_DOWN) {
                        handleInputEvent(controllerBinding.getBindingCombo(), true);
                    }
                    else if (action == KeyEvent.ACTION_UP) {
                        handleInputEvent(controllerBinding.getBindingCombo(), false);
                    }
                    return true;
                }
            }
        }
        return false;
    }

    public void handleInputEvent(Binding binding, boolean isActionDown) {
        handleInputEvent(binding, isActionDown, 0, binding);
    }

    public void handleInputEvent(BindingCombo bindingCombo, boolean isActionDown) {
        handleInputEvent(bindingCombo, isActionDown, 0, bindingCombo);
    }

    public void handleInputEvent(BindingCombo bindingCombo, boolean isActionDown, float offset) {
        handleInputEvent(bindingCombo, isActionDown, offset, bindingCombo);
    }

    public void handleInputEvent(BindingCombo bindingCombo, boolean isActionDown, float offset, Object source) {
        if (bindingCombo == null || bindingCombo.isEmpty()) return;
        // One press, one action: a sequence saved before the mode was hidden presses only its first binding.
        bindingCombo = bindingCombo.withoutSequence();

        if (isGamepadChord(bindingCombo)) {
            handleGamepadChord(bindingCombo, isActionDown, offset, source);
            return;
        }

        if (isActionDown) {
            for (Binding binding : bindingCombo.getBindings()) {
                handleInputEvent(binding, true, offset, source);
            }
        }
        else {
            List<Binding> bindings = bindingCombo.getBindings();
            for (int i = bindings.size() - 1; i >= 0; i--) {
                handleInputEvent(bindings.get(i), false, offset, source);
            }
        }
    }

    private static boolean isGamepadModifier(Binding binding) {
        return binding == Binding.GAMEPAD_BUTTON_L1 || binding == Binding.GAMEPAD_BUTTON_R1 ||
                binding == Binding.GAMEPAD_BUTTON_L2 || binding == Binding.GAMEPAD_BUTTON_R2;
    }

    /** Whether the combo is gamepad shoulders or triggers held with other gamepad buttons, like LT+A. */
    private static boolean isGamepadChord(BindingCombo bindingCombo) {
        boolean hasModifier = false;
        boolean hasButton = false;
        for (Binding binding : bindingCombo.getBindings()) {
            if (!binding.isGamepad() || binding.isGamepadAxis()) return false;
            if (isGamepadModifier(binding)) hasModifier = true;
            else hasButton = true;
        }
        return hasModifier && hasButton;
    }

    /**
     * Presses a chord like LT+A the way a hand does: the modifier first, the button GAMEPAD_MODIFIER_LEAD_MS later,
     * and on release the button before the modifier. A tap that ends before the button went down still sends the
     * whole chord.
     */
    private void handleGamepadChord(BindingCombo chord, boolean isActionDown, float offset, Object source) {
        if (isActionDown) {
            GamepadChord previous = activeGamepadChords.get(chord);
            if (previous != null) {
                // Still held: nothing new to press.
                if (!previous.released) return;
                // Pressed again before the last tap's buttons went down: that tap becomes this press.
                if (!previous.buttonsDown) {
                    previous.released = false;
                    return;
                }
                // Pressed again while the last tap's modifiers are still waiting to go up: start a new press
                // below. Replacing the state makes that pending modifier release do nothing, so they stay down.
            }
            final GamepadChord state = new GamepadChord();
            activeGamepadChords.put(chord, state);
            for (Binding binding : chord.getBindings()) {
                if (isGamepadModifier(binding)) handleInputEvent(binding, true, offset, source);
            }
            commitGamepadState();
            gamepadTimingHandler.postDelayed(() -> {
                if (activeGamepadChords.get(chord) != state) return;
                for (Binding binding : chord.getBindings()) {
                    if (!isGamepadModifier(binding)) handleInputEvent(binding, true, offset, source);
                }
                commitGamepadState();
                state.buttonsDown = true;
                if (state.released) releaseGamepadChord(chord, state, source);
            }, GAMEPAD_MODIFIER_LEAD_MS);
        }
        else {
            GamepadChord state = activeGamepadChords.get(chord);
            if (state == null || state.released) return;
            state.released = true;
            if (state.buttonsDown) releaseGamepadChord(chord, state, source);
        }
    }

    private void releaseGamepadChord(BindingCombo chord, GamepadChord state, Object source) {
        List<Binding> bindings = chord.getBindings();
        for (int i = bindings.size() - 1; i >= 0; i--) {
            if (!isGamepadModifier(bindings.get(i))) handleInputEvent(bindings.get(i), false, 0, source);
        }
        commitGamepadState();
        // The buttons stay down at least GAMEPAD_MIN_PRESS_MS; the modifiers go up after them.
        gamepadTimingHandler.postDelayed(() -> {
            if (activeGamepadChords.get(chord) != state) return;
            activeGamepadChords.remove(chord);
            for (int i = bindings.size() - 1; i >= 0; i--) {
                if (isGamepadModifier(bindings.get(i))) handleInputEvent(bindings.get(i), false, 0, source);
            }
            commitGamepadState();
        }, GAMEPAD_MIN_PRESS_MS + GAMEPAD_MODIFIER_LEAD_MS);
    }

    /**
     * Sends at once every gamepad release still held back and lets go of every chord, for when touch input is cancelled
     * or the profile changes. The caller commits the gamepad state.
     */
    private void flushGamepadTiming() {
        gamepadTimingHandler.removeCallbacksAndMessages(null);
        for (Map.Entry<BindingCombo, GamepadChord> entry : activeGamepadChords.entrySet()) {
            List<Binding> bindings = entry.getKey().getBindings();
            for (int i = bindings.size() - 1; i >= 0; i--) applyGamepadBinding(bindings.get(i), false, 0);
        }
        activeGamepadChords.clear();
        for (Binding binding : pendingGamepadReleases.keySet()) applyGamepadBinding(binding, false, 0);
        pendingGamepadReleases.clear();
        gamepadPressTimes.clear();
    }

    public void handleInputEvent(Binding binding, boolean isActionDown, float offset) {
        handleInputEvent(binding, isActionDown, offset, binding);
    }

    public void handleInputEvent(Binding binding, boolean isActionDown, float offset, Object source) {
        if (binding == null || binding == Binding.NONE) return;

        if (binding == Binding.GYRO_MODIFIER) {
            setGyroModifierPressed(source, isActionDown);
            return;
        }

        if (binding == Binding.OPEN_RADIAL_MENU) {
            if (radialMenuListener != null) radialMenuListener.onRadialMenuButtonStateChanged(isActionDown);
            return;
        }

        if (binding.isGamepad()) {
            if (!binding.isGamepadAxis() && holdGamepadRelease(binding, isActionDown)) return;
            applyGamepadBinding(binding, isActionDown, offset);
        }
        else {
            if (binding == Binding.SHOW_KEYBOARD) {
                if (isActionDown) {
                    if (!showKeyboardPressed) {
                        showKeyboardPressed = true;
                        if (showKeyboardCallback != null) showKeyboardCallback.run();
                    }
                } else {
                    showKeyboardPressed = false;
                }
                return;
            }
            else if (binding == Binding.ALT_ENTER) {
                if (isActionDown) {
                    xServer.injectKeyPress(Binding.KEY_ALT_L.keycode);
                    xServer.injectKeyPress(Binding.KEY_ENTER.keycode);
                }
                else {
                    xServer.injectKeyRelease(Binding.KEY_ENTER.keycode);
                    xServer.injectKeyRelease(Binding.KEY_ALT_L.keycode);
                }
                return;
            }
            else if (binding == Binding.MOUSE_MOVE_LEFT || binding == Binding.MOUSE_MOVE_RIGHT) {
                mouseMoveOffset.x = isActionDown ? (offset != 0 ? offset : (binding == Binding.MOUSE_MOVE_LEFT ? -1 : 1)) : 0;
                if (isActionDown) createMouseMoveTimer();
            }
            else if (binding == Binding.MOUSE_MOVE_DOWN || binding == Binding.MOUSE_MOVE_UP) {
                mouseMoveOffset.y = isActionDown ? (offset != 0 ? offset : (binding == Binding.MOUSE_MOVE_UP ? -1 : 1)) : 0;
                if (isActionDown) createMouseMoveTimer();
            }
            else {
                Pointer.Button pointerButton = binding.getPointerButton();
                if (isActionDown) {
                    if (pointerButton != null) {
                        xServer.injectPointerButtonPress(pointerButton);
                    }
                    else binding.inject(xServer, true);
                }
                else {
                    if (pointerButton != null) {
                        xServer.injectPointerButtonRelease(pointerButton);
                    }
                    else binding.inject(xServer, false);
                }
            }
        }
    }

    /**
     * Notes when a gamepad button goes down, and on release holds it back until the button has been down
     * GAMEPAD_MIN_PRESS_MS, so a quick tap on an on-screen button still lasts a frame the game reads. Returns
     * whether the release was held back; the held-back release commits the gamepad state when it runs.
     */
    private boolean holdGamepadRelease(final Binding binding, boolean isActionDown) {
        long now = SystemClock.uptimeMillis();
        if (isActionDown) {
            Runnable pending = pendingGamepadReleases.remove(binding);
            if (pending != null) gamepadTimingHandler.removeCallbacks(pending);
            if (!gamepadPressTimes.containsKey(binding)) gamepadPressTimes.put(binding, now);
            return false;
        }
        Long pressedAt = gamepadPressTimes.remove(binding);
        long remaining = pressedAt != null ? GAMEPAD_MIN_PRESS_MS - (now - pressedAt) : 0;
        if (remaining <= 0) return false;
        Runnable release = new Runnable() {
            @Override
            public void run() {
                if (pendingGamepadReleases.get(binding) != this) return;
                pendingGamepadReleases.remove(binding);
                applyGamepadBinding(binding, false, 0);
                commitGamepadState();
            }
        };
        Runnable previous = pendingGamepadReleases.put(binding, release);
        if (previous != null) gamepadTimingHandler.removeCallbacks(previous);
        gamepadTimingHandler.postDelayed(release, remaining);
        return true;
    }

    private void applyGamepadBinding(Binding binding, boolean isActionDown, float offset) {
        if (profile == null) return;
        WinHandler winHandler = xServer != null ? xServer.getWinHandler() : null;
        GamepadState state = profile.getGamepadState();

        int buttonIdx = binding.ordinal() - Binding.GAMEPAD_BUTTON_A.ordinal();
        if (buttonIdx <= ExternalController.IDX_BUTTON_R2) {
            if (buttonIdx == ExternalController.IDX_BUTTON_L2) {
                state.triggerL = isActionDown ? 1.0f : 0f;
                state.setPressed(ExternalController.IDX_BUTTON_L2, isActionDown);
            } else if (buttonIdx == ExternalController.IDX_BUTTON_R2) {
                state.triggerR = isActionDown ? 1.0f : 0f;
                state.setPressed(ExternalController.IDX_BUTTON_R2, isActionDown);
            } else
                state.setPressed(buttonIdx, isActionDown);
        }
        else if (binding == Binding.GAMEPAD_LEFT_THUMB_UP || binding == Binding.GAMEPAD_LEFT_THUMB_DOWN) {
            state.thumbLY = updateBaseStickAndGetMixedValue(binding, isActionDown, offset);
        }
        else if (binding == Binding.GAMEPAD_LEFT_THUMB_LEFT || binding == Binding.GAMEPAD_LEFT_THUMB_RIGHT) {
            state.thumbLX = updateBaseStickAndGetMixedValue(binding, isActionDown, offset);
        }
        else if (binding == Binding.GAMEPAD_RIGHT_THUMB_UP || binding == Binding.GAMEPAD_RIGHT_THUMB_DOWN) {
            state.thumbRY = updateBaseStickAndGetMixedValue(binding, isActionDown, offset);
        }
        else if (binding == Binding.GAMEPAD_RIGHT_THUMB_LEFT || binding == Binding.GAMEPAD_RIGHT_THUMB_RIGHT) {
            state.thumbRX = updateBaseStickAndGetMixedValue(binding, isActionDown, offset);
        }
        else if (binding == Binding.GAMEPAD_DPAD_UP || binding == Binding.GAMEPAD_DPAD_RIGHT ||
                 binding == Binding.GAMEPAD_DPAD_DOWN || binding == Binding.GAMEPAD_DPAD_LEFT) {
            state.dpad[binding.ordinal() - Binding.GAMEPAD_DPAD_UP.ordinal()] = isActionDown;
        }

        if (winHandler != null) {
            ExternalController controller = winHandler.getCurrentController();
            if (controller != null) controller.state.copy(state);
        }
    }

    /** Records a non-gyro stick contribution and returns it blended with the gyro value. */
    public synchronized float updateBaseStickAndGetMixedValue(Binding binding, boolean isActionDown, float offset) {
        float base;
        float gyro;
        switch (binding) {
            case GAMEPAD_LEFT_THUMB_UP:
            case GAMEPAD_LEFT_THUMB_DOWN:
                baseThumbLY = updateBaseAxis(baseThumbLY, binding == Binding.GAMEPAD_LEFT_THUMB_UP,
                        isActionDown, offset);
                base = baseThumbLY;
                gyro = gyroThumbLY;
                break;
            case GAMEPAD_LEFT_THUMB_LEFT:
            case GAMEPAD_LEFT_THUMB_RIGHT:
                baseThumbLX = updateBaseAxis(baseThumbLX, binding == Binding.GAMEPAD_LEFT_THUMB_LEFT,
                        isActionDown, offset);
                base = baseThumbLX;
                gyro = gyroThumbLX;
                break;
            case GAMEPAD_RIGHT_THUMB_UP:
            case GAMEPAD_RIGHT_THUMB_DOWN:
                baseThumbRY = updateBaseAxis(baseThumbRY, binding == Binding.GAMEPAD_RIGHT_THUMB_UP,
                        isActionDown, offset);
                base = baseThumbRY;
                gyro = gyroThumbRY;
                break;
            case GAMEPAD_RIGHT_THUMB_LEFT:
            case GAMEPAD_RIGHT_THUMB_RIGHT:
                baseThumbRX = updateBaseAxis(baseThumbRX, binding == Binding.GAMEPAD_RIGHT_THUMB_LEFT,
                        isActionDown, offset);
                base = baseThumbRX;
                gyro = gyroThumbRX;
                break;
            default:
                return 0f;
        }
        return isGyroStickTarget(binding)
                ? Mathf.clamp(base + gyro, -1f, 1f)
                : (isActionDown ? offset : 0f);
    }

    /** Records a physical stick contribution using the source axis' raw direction. */
    public synchronized float updatePhysicalStickAndGetMixedValue(
            Binding binding, boolean isActionDown, float offset, int sourceKeyCode) {
        float base;
        float gyro;
        switch (binding) {
            case GAMEPAD_LEFT_THUMB_UP:
            case GAMEPAD_LEFT_THUMB_DOWN:
                baseThumbLY = updatePhysicalBaseAxis(baseThumbLY, isActionDown, offset, sourceKeyCode);
                base = baseThumbLY;
                gyro = gyroThumbLY;
                break;
            case GAMEPAD_LEFT_THUMB_LEFT:
            case GAMEPAD_LEFT_THUMB_RIGHT:
                baseThumbLX = updatePhysicalBaseAxis(baseThumbLX, isActionDown, offset, sourceKeyCode);
                base = baseThumbLX;
                gyro = gyroThumbLX;
                break;
            case GAMEPAD_RIGHT_THUMB_UP:
            case GAMEPAD_RIGHT_THUMB_DOWN:
                baseThumbRY = updatePhysicalBaseAxis(baseThumbRY, isActionDown, offset, sourceKeyCode);
                base = baseThumbRY;
                gyro = gyroThumbRY;
                break;
            case GAMEPAD_RIGHT_THUMB_LEFT:
            case GAMEPAD_RIGHT_THUMB_RIGHT:
                baseThumbRX = updatePhysicalBaseAxis(baseThumbRX, isActionDown, offset, sourceKeyCode);
                base = baseThumbRX;
                gyro = gyroThumbRX;
                break;
            default:
                return 0f;
        }
        return isGyroStickTarget(binding)
                ? Mathf.clamp(base + gyro, -1f, 1f)
                : (isActionDown ? offset : 0f);
    }

    private static float updateBaseAxis(float current, boolean negativeDirection, boolean isActionDown, float offset) {
        if (isActionDown) return offset;
        if (current == 0f) return 0f;
        boolean currentIsNegative = current < 0f;
        return currentIsNegative == negativeDirection ? 0f : current;
    }

    public static float updatePhysicalBaseAxis(float current, boolean isActionDown, float offset, int sourceKeyCode) {
        if (isActionDown) return offset;
        if (current == 0f) return 0f;
        int sourceDirection = getPhysicalSourceDirection(sourceKeyCode);
        if (sourceDirection == 0) return 0f;
        return (current < 0f) == (sourceDirection < 0) ? 0f : current;
    }

    private static int getPhysicalSourceDirection(int sourceKeyCode) {
        switch (sourceKeyCode) {
            case ExternalControllerBinding.AXIS_X_NEGATIVE:
            case ExternalControllerBinding.AXIS_Y_POSITIVE:
            case ExternalControllerBinding.AXIS_Z_NEGATIVE:
            case ExternalControllerBinding.AXIS_RZ_POSITIVE:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_UP:
                return -1;
            case ExternalControllerBinding.AXIS_X_POSITIVE:
            case ExternalControllerBinding.AXIS_Y_NEGATIVE:
            case ExternalControllerBinding.AXIS_Z_POSITIVE:
            case ExternalControllerBinding.AXIS_RZ_NEGATIVE:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return 1;
            default:
                return 0;
        }
    }

    private boolean isGyroStickTarget(Binding binding) {
        if (gyroMode == GyroSettings.MODE_LEFT_STICK) {
            return binding == Binding.GAMEPAD_LEFT_THUMB_UP
                    || binding == Binding.GAMEPAD_LEFT_THUMB_RIGHT
                    || binding == Binding.GAMEPAD_LEFT_THUMB_DOWN
                    || binding == Binding.GAMEPAD_LEFT_THUMB_LEFT;
        }
        if (gyroMode == GyroSettings.MODE_RIGHT_STICK) {
            return binding == Binding.GAMEPAD_RIGHT_THUMB_UP
                    || binding == Binding.GAMEPAD_RIGHT_THUMB_RIGHT
                    || binding == Binding.GAMEPAD_RIGHT_THUMB_DOWN
                    || binding == Binding.GAMEPAD_RIGHT_THUMB_LEFT;
        }
        return false;
    }

    private void updateGyroMouse(int x, int y) {
        if (xServer == null || (x == 0 && y == 0)) return;
        if (xServer.isRelativeMouseMovement()) {
            xServer.getWinHandler().mouseEvent(MouseEventFlags.MOVE, x, y, 0);
        }
        else {
            xServer.injectPointerMoveDelta(x, y);
        }
    }

    private synchronized void updateGyroStick(boolean rightStick, float x, float y) {
        if (gyroProfile == null) return;
        GamepadState state = gyroProfile.getGamepadState();
        final float mixedX;
        final float mixedY;
        if (rightStick) {
            gyroThumbRX = x;
            gyroThumbRY = y;
            mixedX = Mathf.clamp(baseThumbRX + gyroThumbRX, -1f, 1f);
            mixedY = Mathf.clamp(baseThumbRY + gyroThumbRY, -1f, 1f);
        }
        else {
            gyroThumbLX = x;
            gyroThumbLY = y;
            mixedX = Mathf.clamp(baseThumbLX + gyroThumbLX, -1f, 1f);
            mixedY = Mathf.clamp(baseThumbLY + gyroThumbLY, -1f, 1f);
        }
        if (!state.updateThumbstick(rightStick, mixedX, mixedY)) return;

        WinHandler winHandler = xServer != null ? xServer.getWinHandler() : null;
        if (winHandler != null) {
            ExternalController controller = winHandler.getCurrentController();
            if (controller != null) controller.state.copyThumbstick(state, rightStick);
            winHandler.sendGamepadState();
            winHandler.sendVirtualGamepadState(state);
        }
    }

    private synchronized void resetThumbContributions() {
        ControlsProfile outgoingProfile = gyroProfile;
        baseThumbLX = 0f;
        baseThumbLY = 0f;
        baseThumbRX = 0f;
        baseThumbRY = 0f;
        gyroThumbLX = 0f;
        gyroThumbLY = 0f;
        gyroThumbRX = 0f;
        gyroThumbRY = 0f;

        if (outgoingProfile == null) return;
        GamepadState state = outgoingProfile.getGamepadState();
        state.thumbLX = 0f;
        state.thumbLY = 0f;
        state.thumbRX = 0f;
        state.thumbRY = 0f;

        WinHandler winHandler = xServer != null ? xServer.getWinHandler() : null;
        if (winHandler != null) {
            winHandler.sendGamepadState();
            winHandler.sendVirtualGamepadState(state);
        }
    }

    public Bitmap getIcon(byte id) {
        if (icons[id] == null) {
            Context context = getContext();
            try (InputStream is = context.getAssets().open("inputcontrols/icons/"+id+".png")) {
                icons[id] = BitmapFactory.decodeStream(is);
            }
            catch (IOException e) {}
        }
        return icons[id];
    }
}
