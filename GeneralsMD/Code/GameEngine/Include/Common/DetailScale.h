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
// Added 2026 for the Android port; see NOTICE.md and the git history.

#pragma once

#include <stddef.h>

// DetailScale.h
//
// What the picture is drawn with, while the picture rate this run asked for is not being met.  The frame
// pacer (Common/FramePacer.h) keeps the pace; this keeps the work under the pace, the way a smoothness
// tool does it: the picture rate is the thing that is held, and the detail is the thing that moves.
//
// It only ever takes detail away.  Step 0 is the player's own settings, untouched; each step above it
// reads a model's share of the screen as larger than it is - so the camera's own level-of-detail rule
// picks a coarser level at the same distance - and forbids the finest dynamic (particle) levels.  Nothing
// here reaches the simulation: the level of detail a model draws is a draw-time choice that the logic, a
// pick and a bone lookup never read (W3DScene.cpp), and the particle levels only decide whether a
// client-side effect is born.
//
// The rules, and why each one is there:
//
//   * Down when the picture misses its slot, or when the pass already spends almost the whole slot: a
//     pass with no room left misses the next picture, and the player feels that as a stutter, not as a
//     slower picture.  Waiting for the miss to happen first is what a frame counter does.
//   * Up only when the picture arrives on time AND the pass has a quarter of the slot spare.  The band
//     between the two tests is what stops the detail from breathing: a load sitting on the boundary
//     changes nothing, which is the whole point - "smooth" is a rate that does not wobble.
//   * Down after a short dwell, up after a long one.  A structure collapsing is one heavy picture; a
//     battle that has become too heavy is hundreds.  The way back takes seconds of proven headroom, so
//     the detail does not come back just in time to be taken away again.
//   * Each step is tried before the next is taken, and undone if it bought nothing: the picture is
//     measured before and after, and a step that did not take at least 5% off the frame time is given
//     back and never taken again in this match.  A detail level that costs the picture and buys nothing
//     is worse than a slow picture - and it is what happens when the load is in the logic, which no
//     amount of coarser models can help.
//
// The frame time is a lagging measure: it says what the load did, and by the time it says so the picture
// has already missed its slot.  The number of objects on screen is the leading one - a battle that has
// just doubled in size is the same picture, drawn twice as often - so the display hands it over too
// (note_crowd) and the ladder uses it for three things and no more:
//
//   * It learns what this machine carries.  The crowd the picture held while it had a quarter of the slot
//     spare is the capacity at the step it is drawn with, and a crowd above it is a prediction of a miss
//     rather than a guess.
//   * It steps down before the miss.  A crowd past the capacity, with the pass already spending 85% of the
//     slot, is answered in two pictures instead of a third of a second.
//   * It keeps the detail where it is, and it is what the detail comes back to.  While the crowd is past
//     the capacity the ladder does not step up, however long the picture has been on time: a battle that
//     is still growing is not a machine that has recovered.  A crowd that falls back under the capacity is,
//     and the way up is the normal one.
//
// A crowd on its own never takes anything away: a crowd the picture is comfortable with costs nothing, and
// detail given back for a load that was never there is detail the player lost for nothing.
//
// Nothing here knows about the engine, the display or a clock: it is handed the three numbers a picture
// produces, and the crowd it was drawn with, and it answers with a step, so the whole of it runs in a host
// test (Tests/test_detail_scale.cpp).

namespace zh_detail
{

/** The ladder: 0 is the player's own detail, 3 the least this will ever draw. */
enum { DETAIL_SCALE_STEPS = 4 };

class DetailScale
{
public:
        DetailScale( void );

        /** One picture, in milliseconds: the pass it cost, the interval it took to reach the display (0
                * before the first one), and the interval this run asked for.  A budget of 0 means nothing in
                * this run has said what a picture should take (-noFPSLimit with no display to ask), and the
                * detail is then left exactly where the player put it.  Returns the step now drawn. */
        int note_picture( double pass_ms, double interval_ms, double budget_ms );

        /** Start again at the player's own detail: a new match, a map load, a display made again. */
        void reset( const char *why );

        /** What the picture is about to carry: the objects the last visibility check left on screen, once a
                * picture, before note_picture.  -1 means nothing in this run knows - a device with no scene, a
                * test - and the crowd rules then stay out of the way entirely. */
        void note_crowd( int drawn );

        int step( void ) const { return m_step; }
        /** The coarsest step this match still allows; a step that bought nothing lowers it. */
        int ceiling( void ) const { return m_ceiling; }

        /** How much larger a model's share of the screen is read as, now: 1.0 draws the level the camera
                * asks for, and a step walks this up rather than jumping, so a change is a few pictures of
                * models getting coarser instead of one picture of every model switching level at once. */
        double model_area_scale( void ) const { return m_area_scale; }

        /** How many of the dynamic (particle) levels this step forbids, counted from the finest: 0 leaves
                * the picture's own rule alone, DETAIL_SCALE_STEPS - 1 allows only the coarsest. */
        int particle_steps( void ) const { return m_step; }

        /** The area scale a step stands at, before the ramp. */
        static double step_area_scale( int step );

        /** The load now, as a multiple of the interval this run asked for: 1.0 is a picture on its slot. */
        double load( void ) const { return m_load; }

        /** The crowd now, smoothed, and the crowd this machine was last seen to carry comfortably at the step it
                * is drawn with: the two numbers the crowd rules compare.  The capacity is 0 until the picture has been
                * comfortable once, and it is kept per step - a machine carries more objects at a coarser step, and
                * that is the whole point of taking the step. */
        double crowd( void ) const { return m_crowd; }
        double crowd_capacity( void ) const { return m_capacity[ m_step ]; }
        /** The same for any step: what the way up asks about the step above this one. */
        double crowd_capacity( int step ) const
        { return step >= 0 && step < DETAIL_SCALE_STEPS ? m_capacity[ step ] : 0.0; }
        /** Whether the crowd is past what this machine carries at the step it is drawn with. */
        bool crowded( void ) const;

        /** One line for the log: which step, what it draws with, and what the picture is doing. */
        void describe( char *out, size_t size ) const;

        /** The smoothing and the timers, exposed for the tests that prove the ladder and its dwell. */
        double smoothed_pass_ms( void ) const { return m_pass_ewma_ms; }
        double smoothed_interval_ms( void ) const { return m_interval_ewma_ms; }
        double since_change_ms( void ) const { return m_since_change_ms; }
        /** The wait a step up needs now: it doubles every time a step up has to be undone, so a machine that
                * can only just not afford the detail is asked less and less often. */
        double up_dwell_ms( void ) const { return m_up_dwell_ms; }
        double clock_ms( void ) const { return m_now_ms; }
        const char *last_reason( void ) const { return m_last_reason; }

private:
        double work_ms( void ) const;   ///< what the picture cost: the pass, or the interval when that is worse
        bool crowded_at( int step ) const;
        void step_down( bool prediction );
        void step_up( void );
        void ramp( void );

        int m_step;
        int m_ceiling;
        double m_area_scale;
        double m_load;

        bool m_crowd_known;             ///< a scene handed the crowd over; without it none of the crowd rules run
        int m_crowd_raw;                ///< what the last note_crowd said
        double m_crowd;                 ///< the same, smoothed
        double m_capacity[ DETAIL_SCALE_STEPS ];        ///< the crowd carried with room to spare, per step
        double m_crowd_ms;              ///< how long the crowd has been past the capacity with the slot nearly spent
        double m_stable_crowd;          ///< the crowd the current run of a settled, comfortable picture has been drawn with
        double m_stable_ms;             ///< how long that run has lasted

        double m_now_ms;
        double m_since_change_ms;
        double m_over_ms;               ///< how long the picture has been missing its slot
        double m_under_ms;              ///< how long it has had room to spare

        double m_pass_ewma_ms;
        double m_interval_ewma_ms;

        double m_up_dwell_ms;           ///< how long a step up must be earned for; doubles when one fails
        bool m_probe;                   ///< the last change was a step up, and it has not proved itself yet

        double m_trial_end_ms;          ///< 0 when no step is on trial
        int m_trial_from;               ///< the step the trial stepped down from
        double m_trial_work_ms;         ///< what the picture cost when the trial started

        const char *m_last_reason;
};

}       // namespace zh_detail

/* The engine's one instance: the display feeds it every picture and the scene reads the step. */
zh_detail::DetailScale &DetailScale_Engine( void );

/** The objects the last picture left on screen, before the picture's own numbers: the leading measure. */
void DetailScale_NoteCrowd( int drawn );

/** One picture's three numbers, and the log line a change of step writes. */
void DetailScale_NotePicture( double pass_ms, double interval_ms, double budget_ms );

/** Back to the player's own detail: a new match, a map load, a display made again. */
void DetailScale_Reset( const char *why );

/** Where the change-of-step line goes; the engine passes its DEBUG_LOG.  NULL keeps it silent. */
void DetailScale_SetLog( void (*log)( const char *line ) );

/** Whether the detail scale runs at all: ZH_DETAIL_SCALE=0 restores "the player decides". */
bool DetailScale_Enabled( void );
