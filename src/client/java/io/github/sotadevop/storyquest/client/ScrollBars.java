package io.github.sotadevop.storyquest.client;

import static io.github.sotadevop.storyquest.client.QuestJournalScreen.raised;
import static io.github.sotadevop.storyquest.client.QuestJournalScreen.sunken;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Scroll state and vanilla-style scroll bars for the columns of a journal screen. Each column has
 * its own scroll offset; a bar appears on the column's right edge only when there is something to
 * scroll. The bar can be dragged, and clicking the track jumps there.
 *
 * <p>Usage per frame: draw the column content with {@link #offset}, then call {@link #content} with
 * the content height and {@link #draw} with the bar position. Input methods return true when they
 * used the event.
 */
final class ScrollBars {

	/** Bar width; screens leave this much room right of a scrolling column (plus 1 px gap). */
	static final int WIDTH = 6;
	/** The thumb never gets smaller than this, so it stays easy to grab in long lists. */
	private static final int MIN_THUMB = 12;

	private final int[] scroll;
	private final int[] max;
	private final int[] view;
	/** Track rectangle per column as {x, y0, y1}, or null while the column doesn't scroll. */
	private final int[][] tracks;
	private int dragging = -1;
	private double grabOffset;

	ScrollBars(int columns) {
		scroll = new int[columns];
		max = new int[columns];
		view = new int[columns];
		tracks = new int[columns][];
	}

	int offset(int column) {
		return scroll[column];
	}

	void reset(int column) {
		scroll[column] = 0;
	}

	void set(int column, int value) {
		scroll[column] = Math.clamp(value, 0, Math.max(0, max[column]));
	}

	/** How tall the content is and how much of it fits; clamps the offset. */
	void content(int column, int contentHeight, int visibleHeight) {
		view[column] = visibleHeight;
		max[column] = Math.max(0, contentHeight - visibleHeight);
		scroll[column] = Math.clamp(scroll[column], 0, max[column]);
	}

	/** Draws the bar of a column at x, from y0 to y1 (normally the column's own top and bottom). */
	void draw(GuiGraphicsExtractor g, JournalTheme t, int column, int x, int y0, int y1) {
		if (max[column] <= 0) {
			tracks[column] = null;
			return;
		}
		tracks[column] = new int[] {x, y0, y1};
		sunken(g, x, y0, WIDTH, y1 - y0, t);
		int thumb = thumbHeight(column);
		raised(g, x, thumbY(column, thumb), WIDTH, thumb, t.panel(), t.panelLight(), t.panelDark());
	}

	private int thumbHeight(int column) {
		int[] track = tracks[column];
		int height = track[2] - track[1];
		int content = view[column] + max[column];
		return Math.clamp((long) height * view[column] / Math.max(1, content), MIN_THUMB, height);
	}

	private int thumbY(int column, int thumb) {
		int[] track = tracks[column];
		return track[1] + (int) ((long) (track[2] - track[1] - thumb) * scroll[column] / max[column]);
	}

	boolean over(int column, double x, double y) {
		int[] track = tracks[column];
		return track != null && x >= track[0] && x < track[0] + WIDTH && y >= track[1] && y < track[2];
	}

	/** Left click: grabs the thumb, or jumps to the clicked spot of the track and grabs it there. */
	boolean click(double x, double y) {
		for (int column = 0; column < tracks.length; column++) {
			if (over(column, x, y)) {
				int thumb = thumbHeight(column);
				int top = thumbY(column, thumb);
				grabOffset = y >= top && y < top + thumb ? y - top : thumb / 2.0;
				dragging = column;
				drag(y);
				return true;
			}
		}
		return false;
	}

	boolean drag(double y) {
		if (dragging < 0 || tracks[dragging] == null) {
			return false;
		}
		int[] track = tracks[dragging];
		double free = track[2] - track[1] - thumbHeight(dragging);
		double ratio = free <= 0 ? 0 : (y - grabOffset - track[1]) / free;
		scroll[dragging] = Math.clamp(Math.round(ratio * max[dragging]), 0, max[dragging]);
		return true;
	}

	boolean release() {
		boolean was = dragging >= 0;
		dragging = -1;
		return was;
	}

	/** Mouse wheel over a column (or its bar), {@code step} pixels per notch. */
	void wheel(int column, double amount, int step) {
		scroll[column] = Math.clamp(scroll[column] - (int) Math.round(amount * step), 0, max[column]);
	}
}
