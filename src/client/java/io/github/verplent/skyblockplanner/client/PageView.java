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
 */
final class PageView extends MCEFBrowserImpl {
	private final Layer page = new Layer();
	/** The open list of a drop-down menu, which the browser draws separately. */
	private final Layer list = new Layer();
	private volatile Rectangle listPlace;
	private volatile boolean listOpen;
	private volatile boolean visible = true;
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
		browserRect.setBounds(0, 0, logical(width), logical(height));
		setCloseAllowed();
		createImmediately();
		setWindowlessFrameRate(60);
	}

	private int logical(int pixels) {
		return Math.max(1, (int) Math.ceil(pixels / scale));
	}

	/** @param scale how many pixels of the window one pixel of the page takes */
	void size(int width, int height, float scale) {
		if (width == this.width && height == this.height && scale == this.scale) return;
		this.width = width;
		this.height = height;
		this.scale = scale;
		resize(logical(width), logical(height));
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

	boolean painted() {
		return page.view != null;
	}

	/** Only once the page has loaded. */
	PageKeys keys() {
		if (keys == null) keys = new PageKeys(getDevToolsClient());
		return keys;
	}

	// ---- Mouse, in pixels of the window ----

	void mouseMoved(double px, double py) {
		onMouseMoved(toPage(px - x), toPage(py - y));
	}

	void mousePressed(double px, double py, MouseButtonEvent event, boolean twice) {
		onMouseClicked(new MouseButtonEvent(toPage(px - x), toPage(py - y), event.buttonInfo()), twice);
	}

	void mouseReleased(double px, double py, MouseButtonEvent event) {
		onMouseReleased(new MouseButtonEvent(toPage(px - x), toPage(py - y), event.buttonInfo()));
	}

	void mouseScrolled(double px, double py, double amount) {
		onMouseScrolled(toPage(px - x), toPage(py - y), amount);
	}

	private int toPage(double pixels) {
		return (int) Math.floor(pixels / scale);
	}

	// ---- What the browser asks and tells ----

	@Override
	public boolean getScreenInfo(CefBrowser browser, CefScreenInfo info) {
		info.Set(scale, 32, 8, false, browserRect.getBounds(), browserRect.getBounds());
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
		page.draw(graphics, x, y);
		Rectangle place = listPlace;
		if (listOpen && place != null) list.draw(graphics, x + Math.round(place.x * scale), y + Math.round(place.y * scale));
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

		void draw(GuiGraphicsExtractor graphics, int x, int y) {
			if (view == null) return;
			graphics.blit(view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST),
					x, y, x + texture.getWidth(0), y + texture.getHeight(0), 0, 1, 0, 1);
		}

		void close() {
			if (view != null) view.close();
			if (texture != null) texture.close();
			view = null;
			texture = null;
		}
	}
}
