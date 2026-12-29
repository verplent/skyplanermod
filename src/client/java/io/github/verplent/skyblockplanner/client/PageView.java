package io.github.verplent.skyblockplanner.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.awt.Rectangle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import net.dimaskama.mcef.impl.MCEFBrowserImpl;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import org.cef.CefClient;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefRequestContext;
import org.cef.callback.CefDragData;
import org.cef.handler.CefScreenInfo;
import org.lwjgl.system.MemoryUtil;

/**
 * One of the planner's pages in the embedded browser. In addition to what MCEF's browser does, it can be scaled, shows
 * the lists of drop-down menus, and only copies the part of the page that has changed.
 *
 * <p>One pixel of the window is always one of the browser's own pixels, and the scale is the page's zoom. The browser
 * could also be told that the screen has that scale, but on some desktops it paints in the screen's real scale anyway,
 * and then the mouse is not where the page thinks.
 */
final class PageView extends MCEFBrowserImpl {
	private final Layer page = new Layer();
	/** The open list of a drop-down menu, which the browser draws separately. */
	private final Layer list = new Layer();
	private volatile Rectangle listPlace;
	private volatile boolean listOpen;
	private volatile boolean visible = true;
	private volatile boolean focused;
	private float scale = 1;
	private PageKeys keys;
	/** Where the page is in the window, in pixels. */
	int x;
	int y;
	int width;
	int height;

	PageView(CefClient client, String url, int width, int height, float scale) {
		super(client, url, true, CefRequestContext.getGlobalContext(), null);
		this.width = width;
		this.height = height;
		this.scale = scale;
		browserRect.setBounds(0, 0, width, height);
		setCloseAllowed();
		createImmediately();
		setWindowlessFrameRate(60);
	}

	/** @param scale how many pixels of the window one pixel of the page takes */
	void size(int width, int height, float scale) {
		if (scale != this.scale) {
			this.scale = scale;
			applyScale();
		}
		if (width == this.width && height == this.height) return;
		this.width = width;
		this.height = height;
		resize(width, height);
	}

	void place(Rectangle place, float scale) {
		x = place.x;
		y = place.y;
		size(place.width, place.height, scale);
	}

	/** The browser forgets the zoom of a page that it has not loaded yet. */
	void applyScale() {
		setZoomLevel(Math.log(scale) / Math.log(1.2)); // Each level is 20 percent larger.
	}

	/** A page that is not visible keeps running, but is not copied to the graphics card. */
	void visible(boolean visible) {
		if (this.visible == visible) return;
		this.visible = visible;
		setWindowlessFrameRate(visible ? 60 : 1);
		if (visible) {
			page.stale = true;
			invalidate();
		}
	}

	boolean has(double px, double py) {
		return px >= x && py >= y && px < x + width && py < y + height;
	}

	/** The size of the picture that the browser painted. */
	int[] paintedSize() {
		return new int[] {page.texture.getWidth(0), page.texture.getHeight(0)};
	}

	boolean painted() {
		return page.view != null;
	}

	/**
	 * The browser reports every focus back, and its library answers that by setting the focus again. Without this check
	 * that goes on until the stack is full, which can take the whole game down.
	 */
	@Override
	public void setFocus(boolean focus) {
		if (focused == focus) return;
		focused = focus;
		super.setFocus(focus);
	}

	/** Only once the page has loaded. */
	PageKeys keys() {
		if (keys == null) keys = new PageKeys(getDevToolsClient());
		return keys;
	}

	// ---- Mouse, in pixels of the window ----

	void mouseMoved(double px, double py) {
		onMouseMoved((int) Math.floor(px - x), (int) Math.floor(py - y));
	}

	void mousePressed(double px, double py, MouseButtonEvent event, boolean twice) {
		onMouseClicked(new MouseButtonEvent(Math.floor(px - x), Math.floor(py - y), event.buttonInfo()), twice);
	}

	void mouseReleased(double px, double py, MouseButtonEvent event) {
		onMouseReleased(new MouseButtonEvent(Math.floor(px - x), Math.floor(py - y), event.buttonInfo()));
	}

	void mouseScrolled(double px, double py, double amount) {
		onMouseScrolled((int) Math.floor(px - x), (int) Math.floor(py - y), amount);
	}

	// ---- What the browser asks and tells ----

	@Override
	public boolean getScreenInfo(CefBrowser browser, CefScreenInfo info) {
		info.Set(1, 32, 8, false, browserRect.getBounds(), browserRect.getBounds());
		return true;
	}

	@Override
	public boolean startDragging(CefBrowser browser, CefDragData data, int mask, int x, int y) {
		return false; // Nothing outside of the page can take it.
	}

	@Override
	public void onPopupShow(CefBrowser browser, boolean show) {
		listOpen = show;
		if (!show) list.stale = true;
	}

	@Override
	public void onPopupSize(CefBrowser browser, Rectangle place) {
		listPlace = new Rectangle(place);
	}

	@Override
	public void onPaint(CefBrowser browser, boolean popup, Rectangle[] changed, ByteBuffer buffer, int width, int height) {
		if (!visible || changed.length == 0) return;
		(popup ? list : page).paint(changed, buffer, width, height);
	}

	// ---- Drawing ----

	/** The graphics have to be in pixels of the window. */
	void draw(GuiGraphicsExtractor graphics) {
		page.draw(graphics, x, y, width, height);
		Rectangle place = listPlace;
		if (listOpen && place != null) list.draw(graphics, x + place.x, y + place.y, place.width, place.height);
	}

	@Override
	public void close() {
		visible = false;
		page.close();
		list.close();
		super.close();
	}

	private static final class Layer {
		private GpuTexture texture;
		private GpuTextureView view;
		/** The size of the last picture. Only the browser's thread uses it. */
		private int width;
		private int height;
		/** The next picture has to be copied as a whole. */
		private volatile boolean stale;

		void paint(Rectangle[] changed, ByteBuffer buffer, int width, int height) {
			Rectangle area = new Rectangle(width, height);
			if (width == this.width && height == this.height && !stale) {
				Rectangle part = new Rectangle(changed[0]);
				for (Rectangle more : changed) part.add(more);
				area = area.intersection(part);
				if (area.isEmpty()) return;
			}
			stale = false;
			this.width = width;
			this.height = height;
			Rectangle place = area;
			ByteBuffer copy = copy(buffer, width, place);
			Minecraft.getInstance().execute(() -> upload(copy, width, height, place));
		}

		/** The browser paints BGRA, with the colors already multiplied by the opacity. The game wants neither. */
		private static ByteBuffer copy(ByteBuffer source, int width, Rectangle area) {
			ByteBuffer result = MemoryUtil.memAlloc(area.width * area.height * 4);
			IntBuffer from = source.duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
			IntBuffer to = result.duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
			int next = 0;
			for (int row = area.y; row < area.y + area.height; row++) {
				int start = row * width + area.x;
				for (int i = start; i < start + area.width; i++) {
					int color = from.get(i);
					int alpha = color >>> 24;
					int red = color >> 16 & 0xFF;
					int green = color >> 8 & 0xFF;
					int blue = color & 0xFF;
					if (alpha != 0 && alpha != 0xFF) {
						red = Math.min(0xFF, red * 0xFF / alpha);
						green = Math.min(0xFF, green * 0xFF / alpha);
						blue = Math.min(0xFF, blue * 0xFF / alpha);
					}
					to.put(next++, alpha << 24 | blue << 16 | green << 8 | red);
				}
			}
			return result;
		}

		private void upload(ByteBuffer data, int width, int height, Rectangle area) {
			try {
				var device = RenderSystem.getDevice();
				if (texture == null || texture.getWidth(0) != width || texture.getHeight(0) != height) {
					close();
					texture = device.createTexture("SkyBlock Planner", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
							GpuFormat.RGBA8_UNORM, width, height, 1, 1);
					view = device.createTextureView(texture);
				}
				device.createCommandEncoder().writeToTexture(texture, data, 0, 0, area.x, area.y, area.width, area.height);
			} finally {
				MemoryUtil.memFree(data);
			}
		}

		/** Always fills the whole place, because that is what the mouse goes by. */
		void draw(GuiGraphicsExtractor graphics, int x, int y, int width, int height) {
			if (view == null) return;
			boolean exact = texture.getWidth(0) == width && texture.getHeight(0) == height;
			graphics.blit(view, RenderSystem.getSamplerCache().getClampToEdge(exact ? FilterMode.NEAREST : FilterMode.LINEAR),
					x, y, x + width, y + height, 0, 1, 0, 1);
		}

		void close() {
			if (view != null) view.close();
			if (texture != null) texture.close();
			view = null;
			texture = null;
		}
	}
}
