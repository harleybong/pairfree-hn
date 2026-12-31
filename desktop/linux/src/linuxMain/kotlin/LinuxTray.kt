@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.linux

import io.github.omegadestroyer.pairfree.linux.gio.GDBusConnection
import io.github.omegadestroyer.pairfree.linux.gio.GDBusInterfaceVTable
import io.github.omegadestroyer.pairfree.linux.gio.GDBusMethodInvocation
import io.github.omegadestroyer.pairfree.linux.gio.GError
import io.github.omegadestroyer.pairfree.linux.gio.GVariant
import io.github.omegadestroyer.pairfree.linux.gio.G_BUS_TYPE_SESSION
import io.github.omegadestroyer.pairfree.linux.gio.G_DBUS_CALL_FLAGS_NONE
import io.github.omegadestroyer.pairfree.linux.gio.g_bus_get_sync
import io.github.omegadestroyer.pairfree.linux.gio.g_bus_own_name
import io.github.omegadestroyer.pairfree.linux.gio.g_bus_unown_name
import io.github.omegadestroyer.pairfree.linux.gio.g_dbus_connection_call_sync
import io.github.omegadestroyer.pairfree.linux.gio.g_dbus_connection_emit_signal
import io.github.omegadestroyer.pairfree.linux.gio.g_dbus_connection_register_object
import io.github.omegadestroyer.pairfree.linux.gio.g_dbus_method_invocation_return_value
import io.github.omegadestroyer.pairfree.linux.gio.g_dbus_node_info_lookup_interface
import io.github.omegadestroyer.pairfree.linux.gio.g_dbus_node_info_new_for_xml
import io.github.omegadestroyer.pairfree.linux.gio.g_dbus_node_info_unref
import io.github.omegadestroyer.pairfree.linux.gio.g_error_free
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_builder_add_value
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_builder_end
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_builder_init
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_get_child_value
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_get_int32
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_get_string
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_new_array
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_type_free
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_type_new
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_new_boolean
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_new_dict_entry
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_new_fixed_array
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_new_int32
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_new_object_path
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_new_string
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_new_tuple
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_new_uint32
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_new_variant
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_unref
import io.github.omegadestroyer.pairfree.linux.gio.GVariantBuilder
import io.github.omegadestroyer.pairfree.linux.gio.G_VARIANT_TYPE_VARDICT
import io.github.omegadestroyer.pairfree.linux.gio.G_VARIANT_TYPE_VARIANT
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_type_new_array
import io.github.omegadestroyer.pairfree.ui.TrayBatteryIcon
import io.github.omegadestroyer.pairfree.ui.TrayItem
import io.github.omegadestroyer.pairfree.ui.trayBatteryStrip
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.alloc
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlin.concurrent.AtomicReference

/**
 * Minimal StatusNotifierItem + DBusMenu tray for Linux. Uses GIO on the session bus; no GTK3 AppIndicator dependency.
 * It shows PairFree's icon, activates the window on click, and exposes DesktopApp.trayItems() as a DBusMenu.
 */
internal class LinuxTray(
    private val onActivate: () -> Unit,
    private val itemsProvider: () -> List<TrayItem>,
    private val tipProvider: () -> String,
    /** The live battery icons, one per part; composited into this one StatusNotifier icon. */
    private val iconsProvider: () -> List<TrayBatteryIcon> = { emptyList() },
) {
    private val busName = "org.kde.StatusNotifierItem.PairFree-${platform.posix.getpid()}"
    private var ownerId: UInt = 0u
    private var connection: CPointer<GDBusConnection>? = null
    private var itemReg: UInt = 0u
    private var menuReg: UInt = 0u
    private var revision: UInt = 1u
    private var lastTip: String? = null
    private var lastIconKey: String? = null
    private var shownKey: String? = null
    private val actions = AtomicReference<Map<Int, () -> Unit>>(emptyMap())

    private val ref = StableRef.create(this)

    fun show() {
        memScoped {
            val err = alloc<CPointerVar<GError>>()
            val conn = g_bus_get_sync(G_BUS_TYPE_SESSION, null, err.ptr) ?: run { err.value?.let { g_error_free(it) }; return }
            connection = conn
            registerObjects(conn)
            ownerId = g_bus_own_name(
                G_BUS_TYPE_SESSION,
                busName,
                0u /* G_BUS_NAME_OWNER_FLAGS_NONE */,
                staticCFunction<CPointer<GDBusConnection>?, CPointer<ByteVar>?, COpaquePointer?, Unit> { _, _, userData ->
                    userData?.asStableRef<LinuxTray>()?.get()?.registerHost()
                },
                null,
                null,
                ref.asCPointer(),
                null,
            )
        }
    }

    fun update() {
        val conn = connection ?: return
        val iconKey = iconsProvider().joinToString("|") { "${it.part}:${it.percent}:${it.charging}" }
        val key = trayKey(itemsProvider(), tipProvider()) + "\u0007" + iconKey
        if (key == shownKey) return
        shownKey = key
        if (iconKey != lastIconKey) {
            lastIconKey = iconKey
            emitSignal(conn, "/StatusNotifierItem", "org.kde.StatusNotifierItem", "NewIcon", null)
        }
        memScoped {
            val params = allocArray<CPointerVar<GVariant>>(2)
            params[0] = g_variant_new_uint32(revision)
            params[1] = g_variant_new_int32(0)
            emitSignal(conn, "/StatusNotifierItem/Menu", "com.canonical.dbusmenu", "LayoutUpdated", g_variant_new_tuple(params, 2u))
        }
        revision += 1u
        // The tooltip only changes on the host's screen when it is told to read it again.
        val tip = tipProvider()
        if (tip != lastTip) {
            lastTip = tip
            emitSignal(conn, "/StatusNotifierItem", "org.kde.StatusNotifierItem", "NewToolTip", null)
        }
    }

    /** What the menu and tooltip show, without the callbacks: a new list with the same words needs no new layout. */
    private fun trayKey(items: List<TrayItem>, tip: String): String = buildString {
        append(tip)
        fun action(a: TrayItem.Action) {
            append('\u0001').append(a.text).append('\u0002').append(a.checked).append('\u0003').append(a.enabled)
        }
        fun item(i: TrayItem) {
            when (i) {
                is TrayItem.Action -> action(i)
                is TrayItem.Submenu -> {
                    append('\u0004').append(i.text)
                    i.items.forEach(::action)
                }
                is TrayItem.Info -> append('\u0005').append(i.text)
                TrayItem.Separator -> append('\u0006')
            }
        }
        items.forEach(::item)
    }

    fun dispose() {
        if (ownerId != 0u) { g_bus_unown_name(ownerId); ownerId = 0u }
        ref.dispose()
    }

    private fun registerHost() {
        val conn = connection ?: return
        memScoped {
            val err = alloc<CPointerVar<GError>>()
            val arg = allocArray<CPointerVar<GVariant>>(1)
            arg[0] = g_variant_new_string(busName)
            g_dbus_connection_call_sync(
                conn,
                "org.kde.StatusNotifierWatcher",
                "/StatusNotifierWatcher",
                "org.kde.StatusNotifierWatcher",
                "RegisterStatusNotifierItem",
                g_variant_new_tuple(arg, 1u),
                null,
                G_DBUS_CALL_FLAGS_NONE,
                -1,
                null,
                err.ptr,
            )
            err.value?.let { g_error_free(it) }
        }
    }

    private fun registerObjects(conn: CPointer<GDBusConnection>) {
        memScoped {
            val err = alloc<CPointerVar<GError>>()
            val itemNode = g_dbus_node_info_new_for_xml(SNI_XML, err.ptr)
            err.value?.let { g_error_free(it); err.value = null }
            val menuNode = g_dbus_node_info_new_for_xml(MENU_XML, err.ptr)
            err.value?.let { g_error_free(it); err.value = null }
            val itemIface = itemNode?.let { g_dbus_node_info_lookup_interface(it, "org.kde.StatusNotifierItem") }
            val menuIface = menuNode?.let { g_dbus_node_info_lookup_interface(it, "com.canonical.dbusmenu") }

            val itemVTable = alloc<GDBusInterfaceVTable>()
            itemVTable.method_call = staticCFunction(::onItemMethod)
            itemVTable.get_property = staticCFunction(::onItemGetProperty)
            itemVTable.set_property = null

            val menuVTable = alloc<GDBusInterfaceVTable>()
            menuVTable.method_call = staticCFunction(::onMenuMethod)
            menuVTable.get_property = staticCFunction(::onMenuGetProperty)
            menuVTable.set_property = null

            if (itemIface != null) {
                itemReg = g_dbus_connection_register_object(conn, "/StatusNotifierItem", itemIface, itemVTable.ptr, ref.asCPointer(), null, err.ptr)
                err.value?.let { g_error_free(it); err.value = null }
            }
            if (menuIface != null) {
                menuReg = g_dbus_connection_register_object(conn, "/StatusNotifierItem/Menu", menuIface, menuVTable.ptr, ref.asCPointer(), null, err.ptr)
                err.value?.let { g_error_free(it); err.value = null }
            }
            itemNode?.let { g_dbus_node_info_unref(it) }
            menuNode?.let { g_dbus_node_info_unref(it) }
        }
    }

    private fun emitSignal(conn: CPointer<GDBusConnection>, path: String, iface: String, name: String, params: CPointer<GVariant>?) {
        memScoped {
            val err = alloc<CPointerVar<GError>>()
            g_dbus_connection_emit_signal(conn, null, path, iface, name, params, err.ptr)
            err.value?.let { g_error_free(it) }
        }
    }

    internal fun handleItemMethod(method: String, params: CPointer<GVariant>, invocation: CPointer<GDBusMethodInvocation>) {
        when (method) {
            "Activate", "SecondaryActivate" -> {
                onActivate()
                g_dbus_method_invocation_return_value(invocation, g_variant_new_tuple(null, 0u))
            }
            "Scroll", "ContextMenu" -> g_dbus_method_invocation_return_value(invocation, g_variant_new_tuple(null, 0u))
            else -> g_dbus_method_invocation_return_value(invocation, g_variant_new_tuple(null, 0u))
        }
    }

    internal fun handleItemGetProperty(name: String): CPointer<GVariant>? = when (name) {
        "Category" -> g_variant_new_string("ApplicationStatus")
        "Id" -> g_variant_new_string("PairFree")
        "Title" -> g_variant_new_string("Sonin")
        "Status" -> g_variant_new_string("Active")
        // The battery pixmap where there is one; the theme's headphones where there is not
        // (disconnected, so no old percentage stands in the tray).
        "IconName" -> g_variant_new_string(if (iconsProvider().isEmpty()) "audio-headphones" else "")
        "IconPixmap" -> buildIconPixmap()
        "AttentionIconPixmap" -> buildIconPixmap()
        "ItemIsMenu" -> g_variant_new_boolean(0)
        "Menu" -> g_variant_new_object_path("/StatusNotifierItem/Menu")
        "ToolTip" -> buildTooltip()
        else -> null
    }

    private fun buildTooltip(): CPointer<GVariant>? = memScoped {
        val tip = tipProvider()
        // (sa(iiay)ss) - icon name, icon pixmap array, title, description
        val items = allocArray<CPointerVar<GVariant>>(4)
        items[0] = g_variant_new_string(if (iconsProvider().isEmpty()) "audio-headphones" else "")
        items[1] = buildIconPixmap()!!
        items[2] = g_variant_new_string("Sonin")
        items[3] = g_variant_new_string(tip)
        g_variant_new_tuple(items, 4u)
    }

    /**
     * The battery icons as one a(iiay) pixmap: the parts side by side, ARGB32 in network byte
     * order as the StatusNotifierItem specification asks. Empty where nothing is live.
     */
    private fun buildIconPixmap(): CPointer<GVariant>? = memScoped {
        val strip = trayBatteryStrip(iconsProvider())
            ?: return@memScoped emptyArrayOf("(iiay)")
        val argb = strip.argbBytes()
        val byteType = g_variant_type_new("y")
        val bytes = try {
            argb.usePinned {
                g_variant_new_fixed_array(byteType, it.addressOf(0), argb.size.convert(), 1.convert())
            }
        } finally {
            g_variant_type_free(byteType)
        }
        val tuple = allocArray<CPointerVar<GVariant>>(3)
        tuple[0] = g_variant_new_int32(strip.width)
        tuple[1] = g_variant_new_int32(strip.height)
        tuple[2] = bytes
        val builder = alloc<GVariantBuilder>()
        val arrayType = g_variant_type_new("a(iiay)")
        try {
            g_variant_builder_init(builder.ptr, arrayType)
            g_variant_builder_add_value(builder.ptr, g_variant_new_tuple(tuple, 3u))
            g_variant_builder_end(builder.ptr)
        } finally {
            g_variant_type_free(arrayType)
        }
    }

    internal fun handleMenuMethod(method: String, params: CPointer<GVariant>, invocation: CPointer<GDBusMethodInvocation>) {
        when (method) {
            "GetLayout" -> memScoped {
                val layout = buildLayout() ?: return@memScoped
                val out = allocArray<CPointerVar<GVariant>>(2)
                out[0] = g_variant_new_uint32(revision)
                out[1] = layout
                g_dbus_method_invocation_return_value(invocation, g_variant_new_tuple(out, 2u))
            }
            "GetGroupProperties" -> replyEmptyArray(invocation, "(ia{sv})")
            "Event" -> {
                handleEvent(params)
                g_dbus_method_invocation_return_value(invocation, g_variant_new_tuple(null, 0u))
            }
            "EventGroup" -> replyEmptyArray(invocation, "i")
            "AboutToShow" -> memScoped {
                val out = allocArray<CPointerVar<GVariant>>(1)
                out[0] = g_variant_new_boolean(0)
                g_dbus_method_invocation_return_value(invocation, g_variant_new_tuple(out, 1u))
            }
            else -> g_dbus_method_invocation_return_value(invocation, g_variant_new_tuple(null, 0u))
        }
    }

    internal fun handleMenuGetProperty(name: String): CPointer<GVariant>? = when (name) {
        "Version" -> g_variant_new_uint32(3u)
        "TextDirection" -> g_variant_new_string("ltr")
        "Status" -> g_variant_new_string("normal")
        "IconThemePath" -> emptyArrayOf("s")
        else -> null
    }

    private fun replyEmptyArray(invocation: CPointer<GDBusMethodInvocation>, element: String) = memScoped {
        val out = allocArray<CPointerVar<GVariant>>(1)
        out[0] = emptyArrayOf(element)
        g_dbus_method_invocation_return_value(invocation, g_variant_new_tuple(out, 1u))
    }

    private fun buildLayout(): CPointer<GVariant>? {
        val items = itemsProvider()
        val actionMap = mutableMapOf<Int, () -> Unit>()
        var nextId = 1

        fun buildItem(item: TrayItem): CPointer<GVariant>? {
            val id = nextId++
            return when (item) {
                is TrayItem.Action -> {
                    actionMap[id] = item.run
                    menuItem(id, item.text, enabled = item.enabled, checked = item.checked, toggle = item.checked, children = null)
                }
                is TrayItem.Submenu -> {
                    val childVariants = item.items.mapNotNull { sub ->
                        when (sub) {
                            is TrayItem.Action -> {
                                val sid = nextId++
                                actionMap[sid] = sub.run
                                menuItem(sid, sub.text, enabled = sub.enabled, checked = sub.checked, toggle = sub.checked, children = null)
                            }
                            else -> null
                        }
                    }
                    menuItem(id, item.text, enabled = true, checked = false, toggle = false, children = childVariants)
                }
                is TrayItem.Info -> menuItem(id, item.text, enabled = false, checked = false, toggle = false, children = null)
                TrayItem.Separator -> menuItem(id, "", enabled = true, checked = false, toggle = false, separator = true, children = null)
            }
        }

        val children = items.mapNotNull { buildItem(it) }
        actions.value = actionMap
        return menuItem(0, "", enabled = true, checked = false, toggle = false, children = children)
    }

    private fun menuItem(id: Int, label: String, enabled: Boolean, checked: Boolean, toggle: Boolean, separator: Boolean = false, children: List<CPointer<GVariant>?>?): CPointer<GVariant>? = memScoped {
        // properties: a{sv}
        val bProps = alloc<GVariantBuilder>()
        g_variant_builder_init(bProps.ptr, G_VARIANT_TYPE_VARDICT)
        fun add(name: String, v: CPointer<GVariant>?) {
            if (v != null) g_variant_builder_add_value(bProps.ptr, g_variant_new_dict_entry(g_variant_new_string(name), g_variant_new_variant(v)))
        }
        if (label.isNotEmpty()) add("label", g_variant_new_string(label.replace("_", "__")))
        add("enabled", g_variant_new_boolean(if (enabled) 1 else 0))
        add("visible", g_variant_new_boolean(1))
        if (separator) add("type", g_variant_new_string("separator"))
        if (toggle) {
            add("toggle-type", g_variant_new_string("checkmark"))
            add("toggle-state", g_variant_new_int32(if (checked) 1 else 0))
        }
        val props = g_variant_builder_end(bProps.ptr)

        // children: av
        val bChildren = alloc<GVariantBuilder>()
        g_variant_builder_init(bChildren.ptr, g_variant_type_new_array(G_VARIANT_TYPE_VARIANT))
        children?.forEach { child ->
            if (child != null) g_variant_builder_add_value(bChildren.ptr, g_variant_new_variant(child))
        }
        val childArray = g_variant_builder_end(bChildren.ptr)

        val tupleItems = allocArray<CPointerVar<GVariant>>(3)
        tupleItems[0] = g_variant_new_int32(id)
        tupleItems[1] = props!!
        tupleItems[2] = childArray!!
        g_variant_new_tuple(tupleItems, 3u)
    }

    private fun handleEvent(params: CPointer<GVariant>) {
        // (isvu) id, eventId, data, timestamp
        memScoped {
            val idV = g_variant_get_child_value(params, 0u) ?: return
            val eventV = g_variant_get_child_value(params, 1u) ?: run { g_variant_unref(idV); return }
            val id = io.github.omegadestroyer.pairfree.linux.gio.g_variant_get_int32(idV)
            val event = g_variant_get_string(eventV, null)?.toKString() ?: ""
            g_variant_unref(idV)
            g_variant_unref(eventV)
            if (event == "clicked") {
                actions.value[id]?.invoke()
            }
        }
    }

    private companion object {
        const val SNI_XML = """<node>
  <interface name="org.kde.StatusNotifierItem">
    <method name="Activate"><arg name="x" type="i" direction="in"/><arg name="y" type="i" direction="in"/></method>
    <method name="SecondaryActivate"><arg name="x" type="i" direction="in"/><arg name="y" type="i" direction="in"/></method>
    <method name="Scroll"><arg name="delta" type="i" direction="in"/><arg name="orientation" type="s" direction="in"/></method>
    <property name="Category" type="s" access="read"/>
    <property name="Id" type="s" access="read"/>
    <property name="Title" type="s" access="read"/>
    <property name="Status" type="s" access="read"/>
    <property name="IconName" type="s" access="read"/>
    <property name="IconPixmap" type="a(iiay)" access="read"/>
    <property name="AttentionIconPixmap" type="a(iiay)" access="read"/>
    <property name="ItemIsMenu" type="b" access="read"/>
    <property name="Menu" type="o" access="read"/>
    <property name="ToolTip" type="(sa(iiay)ss)" access="read"/>
    <signal name="NewTitle"/>
    <signal name="NewIcon"/>
    <signal name="NewToolTip"/>
    <signal name="NewStatus"><arg name="status" type="s"/></signal>
  </interface>
</node>"""

        const val MENU_XML = """<node>
  <interface name="com.canonical.dbusmenu">
    <method name="GetLayout">
      <arg name="parentId" type="i" direction="in"/>
      <arg name="recursionDepth" type="i" direction="in"/>
      <arg name="propertyNames" type="as" direction="in"/>
      <arg name="revision" type="u" direction="out"/>
      <arg name="layout" type="(ia{sv}av)" direction="out"/>
    </method>
    <method name="GetGroupProperties">
      <arg name="ids" type="ai" direction="in"/>
      <arg name="propertyNames" type="as" direction="in"/>
      <arg name="properties" type="a(ia{sv})" direction="out"/>
    </method>
    <method name="Event">
      <arg name="id" type="i" direction="in"/>
      <arg name="eventId" type="s" direction="in"/>
      <arg name="data" type="v" direction="in"/>
      <arg name="timestamp" type="u" direction="in"/>
    </method>
    <method name="EventGroup">
      <arg name="events" type="a(isvu)" direction="in"/>
      <arg name="idErrors" type="ai" direction="out"/>
    </method>
    <method name="AboutToShow">
      <arg name="id" type="i" direction="in"/>
      <arg name="needUpdate" type="b" direction="out"/>
    </method>
    <property name="Version" type="u" access="read"/>
    <property name="TextDirection" type="s" access="read"/>
    <property name="Status" type="s" access="read"/>
    <property name="IconThemePath" type="as" access="read"/>
    <signal name="LayoutUpdated"><arg name="revision" type="u"/><arg name="parent" type="i"/></signal>
  </interface>
</node>"""
    }
}

private fun onItemMethod(
    connection: CPointer<GDBusConnection>?,
    sender: CPointer<ByteVar>?,
    objectPath: CPointer<ByteVar>?,
    interfaceName: CPointer<ByteVar>?,
    methodName: CPointer<ByteVar>?,
    parameters: CPointer<GVariant>?,
    invocation: CPointer<GDBusMethodInvocation>?,
    userData: COpaquePointer?,
) {
    val tray = userData?.asStableRef<LinuxTray>()?.get() ?: return
    val method = methodName?.toKString() ?: return
    if (parameters != null && invocation != null) tray.handleItemMethod(method, parameters, invocation)
}

private fun onItemGetProperty(
    connection: CPointer<GDBusConnection>?,
    sender: CPointer<ByteVar>?,
    objectPath: CPointer<ByteVar>?,
    interfaceName: CPointer<ByteVar>?,
    propertyName: CPointer<ByteVar>?,
    error: CPointer<CPointerVar<GError>>?,
    userData: COpaquePointer?,
): CPointer<GVariant>? {
    val tray = userData?.asStableRef<LinuxTray>()?.get() ?: return null
    return tray.handleItemGetProperty(propertyName?.toKString() ?: return null)
}

private fun onMenuMethod(
    connection: CPointer<GDBusConnection>?,
    sender: CPointer<ByteVar>?,
    objectPath: CPointer<ByteVar>?,
    interfaceName: CPointer<ByteVar>?,
    methodName: CPointer<ByteVar>?,
    parameters: CPointer<GVariant>?,
    invocation: CPointer<GDBusMethodInvocation>?,
    userData: COpaquePointer?,
) {
    val tray = userData?.asStableRef<LinuxTray>()?.get() ?: return
    val method = methodName?.toKString() ?: return
    if (parameters != null && invocation != null) tray.handleMenuMethod(method, parameters, invocation)
}

private fun onMenuGetProperty(
    connection: CPointer<GDBusConnection>?,
    sender: CPointer<ByteVar>?,
    objectPath: CPointer<ByteVar>?,
    interfaceName: CPointer<ByteVar>?,
    propertyName: CPointer<ByteVar>?,
    error: CPointer<CPointerVar<GError>>?,
    userData: COpaquePointer?,
): CPointer<GVariant>? {
    val tray = userData?.asStableRef<LinuxTray>()?.get() ?: return null
    return tray.handleMenuGetProperty(propertyName?.toKString() ?: return null)
}

/** An empty array of [element]s: GLib cannot make one without knowing their type. */
private fun emptyArrayOf(element: String): CPointer<GVariant>? {
    val type = g_variant_type_new(element)
    try {
        return g_variant_new_array(type, null, 0u)
    } finally {
        g_variant_type_free(type)
    }
}
