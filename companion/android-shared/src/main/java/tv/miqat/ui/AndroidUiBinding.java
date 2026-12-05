package tv.miqat.ui;

import tv.miqat.core.UiContract;
import tv.miqat.core.UiControl;

public record AndroidUiBinding(UiControl control, Widget widget, String state, String reason) {
    public enum Widget {
        LIST, SEGMENTS, CAROUSEL, SWITCH, STEPPER, COMPASS, BUTTON, DISCLOSURE, HIDDEN
    }

    public UiControl require(Widget expected) {
        if (widget != expected) throw new IllegalStateException(control.getId() + " uses " + widget + " " + reason);
        return control;
    }

    public abstract static class Control {
        private final UiControl control;

        Control(String id, String kind) {
            control = UiContract.INSTANCE.bind(id, kind);
        }

        final AndroidUiBinding hidden(String state, String reason) {
            return new AndroidUiBinding(control, Widget.HIDDEN, state, reason);
        }

        final AndroidUiBinding show(Widget widget) {
            return new AndroidUiBinding(control, widget, "", "");
        }
    }

    public static final class Choice extends Control {
        Choice(String id) { super(id, "choice"); }
        public AndroidUiBinding list() { return show(Widget.LIST); }
        public AndroidUiBinding segments() { return show(Widget.SEGMENTS); }
        public AndroidUiBinding carousel() { return show(Widget.CAROUSEL); }
    }

    public static final class Toggle extends Control {
        Toggle(String id) { super(id, "toggle"); }
        public AndroidUiBinding switchRow() { return show(Widget.SWITCH); }
    }

    public static final class NumberControl extends Control {
        NumberControl(String id) { super(id, "number"); }
        public AndroidUiBinding stepper() { return show(Widget.STEPPER); }
        public AndroidUiBinding compass() { return show(Widget.COMPASS); }
    }

    public static final class Action extends Control {
        Action(String id) { super(id, "action"); }
        public AndroidUiBinding button() { return show(Widget.BUTTON); }
        public AndroidUiBinding disclosure() { return show(Widget.DISCLOSURE); }
    }
}
