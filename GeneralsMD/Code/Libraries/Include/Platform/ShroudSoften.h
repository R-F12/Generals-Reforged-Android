// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL section 7 apply: see LICENSE.md.

#ifndef SHROUDSOFTEN_H
#define SHROUDSOFTEN_H

#include <cmath>

/*
** The fog of war's fade on the renderers without Direct3D 11's GPU pass.
**
** Direct3D 11 eases the shroud on the GPU (DX11PostProcessClass::Soften_Shroud, in
** Libraries/Source/WWVegas/WW3D2/dx11post.cpp): the level each cell shows moves toward what logic
** wrote over a few tenths of a second instead of stepping to it.  The SDL3 GPU and GLES renderers
** have no such pass, so a cell went from black to clear in one frame there and a unit's sight
** moved as a row of hard squares, where the same sight feathers in on the machine the picture was
** designed on.
**
** This is the same easing, in the engine and on the CPU, over the shroud's own 16-bit words, so
** the terrain stage, the post chain and both backends sample an eased texture and nothing in
** either renderer changes.  The numbers are Direct3D 11's, and mean what they mean there:
**
**   DECAY_SECONDS   the time constant a cell covers 1 - exp(-seconds / DECAY_SECONDS) of its gap over;
**   SWING_SECONDS   the floor that lands any gap in at most this long, whatever the frame rate;
**   SETTLE_SECONDS  how long after the last write the easing keeps running.
**
** The smoothing Direct3D 11 does afterwards is left to the texture's own bilinear filter, which
** already rounds the ramp between cells, and to the magnification the terrain stage applies to it.
**
** Everything here is arithmetic on plain arrays: a host test pins the fade, the exact landing and
** the settling without a device or a driver (Tests/run_shroud_soften_test.sh).
*/

namespace ShroudSoften
{
/// The time constant of the easing: a cell covers this much of its gap in this long.
const float DECAY_SECONDS = 0.1f;
/// The floor that lands any gap in at most this long, whatever the frame rate.
const float SWING_SECONDS = 0.4f;
/// How long after the last write the easing keeps running.
const float SETTLE_SECONDS = 0.6f;

enum { CHANNEL_MAX = 4 };

/// How a shroud word's channels are packed: the texture's 5:6:5, or the debug fog of war's 4:4:4:4.
struct Channels
{
	int Shift[CHANNEL_MAX];
	int Mask[CHANNEL_MAX];
	int Count;
};

/// The packing a shroud texture of this mode uses.
inline Channels Channels_Of(bool fogOfWar)
{
	Channels channels;
	for (int channel = 0; channel < CHANNEL_MAX; ++channel) {
		channels.Shift[channel] = 0;
		channels.Mask[channel] = 0;
	}
	if (fogOfWar) {
		for (int channel = 0; channel < 4; ++channel) {
			channels.Shift[channel] = 12 - 4 * channel;
			channels.Mask[channel] = 0xf;
		}
		channels.Count = 4;
	} else {
		channels.Shift[0] = 11;
		channels.Shift[1] = 5;
		channels.Shift[2] = 0;
		channels.Mask[0] = 0x1f;
		channels.Mask[1] = 0x3f;
		channels.Mask[2] = 0x1f;
		channels.Count = 3;
	}
	return channels;
}

/// A grid of shroud words: the cells and the border's ring round them.
struct Grid
{
	unsigned short *Words;
	int Width;
	int Height;
	int Stride;	///< words a row
};

/// One channel of a word, 0 to its mask.
inline int Channel_Level(unsigned short word, int shift, int mask)
{
	return (int)((word >> shift) & mask);
}

/// The word with one channel set to `level`, clamped to the channel and the rest untouched.
inline unsigned short With_Channel(unsigned short word, int shift, int mask, float level)
{
	int value = (int)(level + 0.5f);
	if (value < 0) {
		value = 0;
	}
	if (value > mask) {
		value = mask;
	}
	const unsigned short bits = (unsigned short)(mask << shift);
	return (unsigned short)((word & (unsigned short)~bits) | (unsigned short)(value << shift));
}

/**
	Eases `held` toward `wanted` by `seconds` of wall time: every channel covers
	1 - exp(-seconds / DECAY_SECONDS) of its gap, and never less than seconds / SWING_SECONDS of
	its whole range, so a change lands exactly and no later than SWING_SECONDS.  `fresh` takes
	`wanted` as it stands, which is what a new map, or the first picture of one, does.

	Returns true while any texel still differs, which is what keeps the caller's passes running.

	Both grids are the same size and `held` is written; `wanted` is only read.  A texel's channels
	move apart from one another, so a shroud that is not black keeps its hue as it clears.
*/
inline bool Ease(const Grid &wanted, const Grid &held, const Channels &channels, float seconds,
	bool fresh)
{
	if (wanted.Words == NULL || held.Words == NULL || wanted.Width <= 0 || wanted.Height <= 0) {
		return false;
	}
	if (!(seconds > 0.0f)) {
		seconds = 0.0f;
	}
	const float decay = fresh ? 1.0f : 1.0f - expf(-seconds / DECAY_SECONDS);
	bool moving = false;
	for (int row = 0; row < wanted.Height; ++row) {
		const unsigned short *wantRow = wanted.Words + (long)row * wanted.Stride;
		unsigned short *heldRow = held.Words + (long)row * held.Stride;
		for (int column = 0; column < wanted.Width; ++column) {
			const unsigned short want = wantRow[column];
			unsigned short word = heldRow[column];
			bool changed = false;
			for (int channel = 0; channel < channels.Count; ++channel) {
				const int shift = channels.Shift[channel];
				const int mask = channels.Mask[channel];
				if (mask == 0) {
					continue;
				}
				const float from = (float)Channel_Level(word, shift, mask);
				const float gap = (float)Channel_Level(want, shift, mask) - from;
				if (gap == 0.0f) {
					continue;
				}
				// the frame's share of the whole range, so a whole swing cannot outlast SWING_SECONDS
				const float floorStep = seconds / SWING_SECONDS * (float)mask;
				float step = fabsf(gap) * decay;
				if (step < floorStep) {
					step = floorStep;
				}
				if (step > fabsf(gap)) {
					step = fabsf(gap);
				}
				word = With_Channel(word, shift, mask, from + (gap > 0.0f ? step : -step));
				changed = true;
			}
			if (changed) {
				heldRow[column] = word;
				moving = true;
			}
		}
	}
	return moving;
}

}	// namespace ShroudSoften

#endif // SHROUDSOFTEN_H
