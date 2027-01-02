/*
**      Copyright 2026 İlyas Akın
**      Additional terms under GNU GPL section 7 apply: see LICENSE.md.
**
**      This program is free software: you can redistribute it and/or modify
**      it under the terms of the GNU General Public License as published by
**      the Free Software Foundation, either version 3 of the License, or
**      (at your option) any later version.
**
**      This program is distributed in the hope that it will be useful,
**      but WITHOUT ANY WARRANTY; without even the implied warranty of
**      MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
**      GNU General Public License for more details.
**
**      You should have received a copy of the GNU General Public License
**      along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL section 7 apply: see LICENSE.md.

// The fog of war's fade: the easing the renderers without Direct3D 11's GPU pass run, on the
// shroud's own words.  Pure arithmetic, so this runs on the host with no device.

#include "Platform/ShroudSoften.h"

#include <cstdio>
#include <cstring>
#include <vector>

static int failures = 0;
static int checks = 0;

static void expect(bool ok, const char *what)
{
	++checks;
	if (!ok) {
		std::fprintf(stderr, "FAIL %s\n", what);
		++failures;
	}
}

/// A one-row grid of `count` words, black (all channels dark) or clear white.
struct Row
{
	std::vector<unsigned short> Words;

	explicit Row(int count, unsigned short value) : Words(count, value) {}

	ShroudSoften::Grid Grid_Of()
	{
		ShroudSoften::Grid grid;
		grid.Words = &Words[0];
		grid.Width = (int)Words.size();
		grid.Height = 1;
		grid.Stride = (int)Words.size();
		return grid;
	}
};

static unsigned short word_of(int red, int green, int blue)
{
	return (unsigned short)((red << 11) | (green << 5) | blue);
}

/// What a shroud of the game's shroud colour at `level` holds: the level times the colour, and
/// white where the level is clear.
static unsigned short shroud_word(int level, int red, int green, int blue)
{
	if (level >= 255) {
		return word_of(31, 63, 31);
	}
	const int r = level * red / 255, g = level * green / 255, b = level * blue / 255;
	return word_of((r & 0xf8) >> 3, (g & 0xfc) >> 2, (b & 0xf8) >> 3);
}

int main(void)
{
	const ShroudSoften::Channels channels = ShroudSoften::Channels_Of(false);

	// The packing the texture uses: 5:6:5, green the channel with the precision.
	expect(channels.Count == 3, "the shroud texture packs three channels");
	expect(channels.Mask[1] == 0x3f, "the shroud's green is the six-bit channel");
	expect(ShroudSoften::Channel_Level(word_of(31, 63, 31), channels.Shift[0], channels.Mask[0]) == 31,
		"a clear white reads as the top of every channel");
	expect(ShroudSoften::Channels_Of(true).Count == 4, "the debug fog of war packs four");

	// A cell that logic clears is not clear at once: it fades, and each frame is a step of the gap
	// that the decay allows, so the first frames move most of it.
	{
		Row wanted(1, shroud_word(255, 0, 0, 0));
		Row held(1, shroud_word(0, 0, 0, 0));
		ShroudSoften::Grid want = wanted.Grid_Of(), have = held.Grid_Of();
		const int start = ShroudSoften::Channel_Level(held.Words[0], channels.Shift[1], channels.Mask[1]);
		expect(ShroudSoften::Ease(want, have, channels, 0.016f, false), "a clearing cell keeps easing");
		const int afterOne = ShroudSoften::Channel_Level(held.Words[0], channels.Shift[1], channels.Mask[1]);
		const int afterGap = 63 - start;
		expect(afterOne > start, "one frame moves a clearing cell");
		expect(afterOne - start < afterGap / 2,
			"one frame of a 60 Hz frame time covers well under half the gap");
		for (int frame = 0; frame < 120; ++frame) {
			ShroudSoften::Ease(want, have, channels, 0.016f, false);
		}
		expect(held.Words[0] == wanted.Words[0], "the cell lands exactly on what logic wrote");
		expect(!ShroudSoften::Ease(want, have, channels, 0.016f, false),
			"a settled cell reports nothing moving");
	}

	// A whole swing lands in SWING_SECONDS even at a frame rate the decay alone would leave short:
	// the floor is the frame's share of the range.
	{
		Row wanted(1, shroud_word(255, 0, 0, 0));
		Row held(1, shroud_word(0, 0, 0, 0));
		ShroudSoften::Grid want = wanted.Grid_Of(), have = held.Grid_Of();
		int frames = 0;
		while (ShroudSoften::Ease(want, have, channels, 0.016f, false) && frames < 1000) {
			++frames;
		}
		expect(held.Words[0] == wanted.Words[0], "the swing completes");
		expect(frames * 0.016f <= ShroudSoften::SWING_SECONDS + 0.017f,
			"a whole swing completes inside SWING_SECONDS at 60 Hz");
	}
	{
		// At 10 Hz the decay alone would cover 1 - exp(-0.1/0.1) = 63% a frame, so the floor is what
		// bounds the swing at four frames.
		Row wanted(1, shroud_word(255, 0, 0, 0));
		Row held(1, shroud_word(0, 0, 0, 0));
		ShroudSoften::Grid want = wanted.Grid_Of(), have = held.Grid_Of();
		int frames = 0;
		while (ShroudSoften::Ease(want, have, channels, 0.1f, false) && frames < 1000) {
			++frames;
		}
		expect(frames * 0.1f <= ShroudSoften::SWING_SECONDS + 0.11f,
			"a whole swing completes inside SWING_SECONDS at 10 Hz");
	}

	// Fresh: a new map, or the first picture of one, is what logic wrote, not a fade out of the
	// last map's levels.
	{
		Row wanted(1, shroud_word(255, 0, 0, 0));
		Row held(1, shroud_word(0, 0, 0, 0));
		ShroudSoften::Grid want = wanted.Grid_Of(), have = held.Grid_Of();
		ShroudSoften::Ease(want, have, channels, 0.0f, true);
		expect(held.Words[0] == wanted.Words[0], "a fresh grid takes the written value at once");
		expect(!ShroudSoften::Ease(want, have, channels, 0.016f, false),
			"and reports itself settled from then on");
	}

	// A shroud that is not black keeps its hue as it clears: the channels move apart, each by its
	// own share, so the channels the shroud colour leaves dark stay dark.
	{
		// the game's red shroud, at two levels logic sets as a cell clears
		const unsigned short redShroud = shroud_word(160, 255, 0, 0);
		Row wanted(1, shroud_word(200, 255, 0, 0));
		Row held(1, redShroud);
		ShroudSoften::Grid want = wanted.Grid_Of(), have = held.Grid_Of();
		ShroudSoften::Ease(want, have, channels, 0.05f, false);
		const int red = ShroudSoften::Channel_Level(held.Words[0], channels.Shift[0], channels.Mask[0]);
		const int green = ShroudSoften::Channel_Level(held.Words[0], channels.Shift[1], channels.Mask[1]);
		const int blue = ShroudSoften::Channel_Level(held.Words[0], channels.Shift[2], channels.Mask[2]);
		expect(red > ShroudSoften::Channel_Level(redShroud, channels.Shift[0], channels.Mask[0]),
			"the red channel of a red shroud rises as the cell clears");
		expect(green == 0 && blue == 0, "the channels a shroud colour leaves dark stay dark");
	}

	// Covering a cell eases the other way and lands too, and a cell nobody writes does not move.
	{
		Row wanted(3, shroud_word(255, 0, 0, 0));
		Row held(3, shroud_word(0, 0, 0, 0));
		held.Words[0] = shroud_word(255, 0, 0, 0);
		held.Words[1] = shroud_word(255, 0, 0, 0);
		held.Words[2] = shroud_word(255, 0, 0, 0);
		wanted.Words[1] = shroud_word(0, 0, 0, 0);
		ShroudSoften::Grid want = wanted.Grid_Of(), have = held.Grid_Of();
		// two frames of 0.25 s: the floor is a quarter of the range a frame, so the second lands it
		ShroudSoften::Ease(want, have, channels, 0.25f, false);
		expect(held.Words[1] != wanted.Words[1], "a cell the fog covers does not go dark in one frame");
		ShroudSoften::Ease(want, have, channels, 0.25f, false);
		expect(held.Words[1] == wanted.Words[1], "and is dark inside SWING_SECONDS");
		expect(held.Words[0] == wanted.Words[0] && held.Words[2] == wanted.Words[2],
			"the cells either side of it are untouched");
	}

	// A cleared map, then a shrouded one: the settle's clock is the caller's, but the easing itself
	// never needs more than SWING_SECONDS, which is what lets SETTLE_SECONDS cover it.
	expect(ShroudSoften::SETTLE_SECONDS > ShroudSoften::SWING_SECONDS,
		"the settle outlasts the longest swing");

	// Empty input is answered, not crashed on.
	{
		ShroudSoften::Grid empty = { NULL, 0, 0, 0 };
		ShroudSoften::Grid none = { NULL, 0, 0, 0 };
		expect(!ShroudSoften::Ease(empty, none, channels, 0.016f, false), "no grid moves nothing");
	}

	if (failures != 0) {
		std::fprintf(stderr, "FAIL %d of %d shroud-soften checks\n", failures, checks);
		return 1;
	}
	std::printf("OK %d shroud-soften checks passed\n", checks);
	return 0;
}
