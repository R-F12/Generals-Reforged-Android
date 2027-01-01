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

// AdaptiveDetailGovernor.h
//
// Frame rate is the contract.  Rendering complexity is the variable.
//
// The frame pacer (Common/FramePacer.h) holds the picture rate this run asked for; this keeps the work
// under that rate.  It is the same bargain a desktop smoothness tool makes: the rate is the thing held,
// the detail is the thing that moves.  Nothing here touches the simulation - the level a model is drawn
// at is a draw-time choice that the logic, a pick and a bone lookup never read (W3DScene.cpp), and no
// file under GameLogic or GameNetwork includes this header (Tests/run_adaptive_detail_governor_test.sh
// checks both).
//
// What it may move, and what it may not:
//
//   * A model's share of the screen is read as larger than it is, so the camera's own level-of-detail
//     rule (W3DScene.cpp chooseLODByScreenSize) answers the same distance with a coarser level through
//     its own margin, whole-model floor and attachment requirement.  No second LOD rule exists, no mesh
//     data is written, and Full Detail at Distance is answered before this is consulted at all.
//   * The dynamic (particle) level is NOT moved.  One knob - the level index - sets both the particle
//     birth threshold (which decides whether an explosion, a death or a dust trail is born at all) and a
//     stateful skip mask that counts particle creation attempts.  The first mixes shape-only effects with
//     the effects a player reads a battle by, and the second is timing- and count-dependent, so neither
//     the "shape only" class nor the "understands the game" class can be separated from the third.  The
//     per-level thresholds live in the shipped GameLOD.ini, which is data this tree does not contain and
//     must not modify.  With no provable separation, the game's own level is left where it is, and the
//     measured frame-time trial below cannot attribute a gain to particles in any case.
//
// The rules, and why each one is there:
//
//   * Down when the picture misses its slot, or when the pass already spends almost the whole slot: a pass
//     with no room left misses the next picture, and the player feels that as a stutter, not as a slower
//     picture.  Waiting for the miss to happen first is what a frame counter does.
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
//   * A picture the player is not watching - a load screen, a map load, a paused match, the shell map -
//     is suspended: it neither counts towards a step nor proves a probe, and a pause cannot earn the
//     detail back over the seconds it sat still.  A sample nobody measured (a NaN, a wrapped clock, a
//     negative time) is not a sample at all, and a single stalled picture (a breakpoint, a hitch, a display
//     made again) is bounded: it is read as at most ten slots, which the smoothing forgets in about four
//     pictures, far inside the dwell that would take a step.  So one discontinuity cannot be mistaken for a
//     load, and a picture that really is eight times its slot is still told apart from one at six.
//
// The frame time is a lagging measure.  It says what the load did, and by the time it says so the picture
// has already missed its slot and the player has already felt it.  What a picture is *about* to carry is on
// the screen: the objects the visibility check left visible, which is the crowd a big battle puts on the
// map.  The display hands that over too (note_crowd), and the ladder uses it for three things and no more:
//
//   * It learns what the machine carries.  The crowd a picture was drawn with while it had a quarter of the
//     slot spare is the capacity at that step, kept per step, because a coarser step carries more objects -
//     which is the whole point of taking it.  It is only learned from a crowd that has been the same crowd
//     for as long as a trial takes, so the moment a crowd arrives, before it costs anything, does not teach
//     a capacity the machine cannot hold.
//   * It answers the miss before it happens.  A crowd past the capacity, with the pass already spending 85%
//     of the slot, takes a step within two pictures instead of the third of a second of misses the frame
//     time would wait for.  That step is a prediction and not a repair, so it is not put on the trial that
//     undoes steps which bought nothing: the trial would read its own success - a picture that stayed on
//     time - as a step that bought nothing, and undo it.
//   * It is what the detail comes back to.  The way up asks the finer step's capacity, not this one's: the
//     picture is comfortable here *because* the step was taken, so asking this step would let the detail
//     bounce straight back into the load it was taken out of.  When the crowd thins to what the machine
//     carried at the finer step, the normal wait applies and the detail returns.
//
// A crowd the picture is comfortable with never takes anything away - it is, by definition, what the machine
// carries - and a run whose scene says nothing about the crowd (a device with no scene, a test) behaves
// exactly as it did before there was one.
//
// Nothing here knows about the engine, the display, a clock or a GPU: it is handed the numbers a picture
// produces and it answers with a step, so the whole of it runs in a host test
// (Tests/test_adaptive_detail_governor.cpp) with no Android, GLES or Vulkan anywhere near it.

namespace zh_adaptive_detail
{

/** The ladder: 0 is the player's own detail, 3 the least this will ever draw. */
enum { ADAPTIVE_DETAIL_STEPS = 4 };

/** The coarsest step the ladder has. */
enum { ADAPTIVE_DETAIL_MAX_STEP = ADAPTIVE_DETAIL_STEPS - 1 };

class AdaptiveDetailGovernor
        {
        public:
        AdaptiveDetailGovernor( void );

        /** One picture the player is watching, in milliseconds: what the pass cost (0 when the pacer measured
         * none, which is the uncapped case), the interval it took to reach the display (0 before the first
         * one), and the interval this run asked for.  A budget of 0 means nothing in this run has said what a
         * picture should take (-noFPSLimit with no display to ask), and the detail is then left exactly where
         * the player put it.  Returns the step now drawn. */
        int note_picture( double pass_ms, double interval_ms, double budget_ms );

        /** What the picture is about to carry: the objects the last visibility check left on screen, once a
         * picture, before note_picture.  -1 means nothing in this run knows - a device with no scene, a test -
         * and the crowd rules then stay out of the way entirely. */
        void note_crowd( int drawn );

        /** A picture that must not judge anything: a paused match, a map loading, a load screen, the shell map.
         * The step is left alone and both dwells are cleared, so time spent there neither earns a step nor
         * proves a step up.  `why` is a short code for the log ("paused", "loading", "shell"). */
        void suspend( const char *why );

        /** Start again at the player's own detail: a new match, a map load, a display made again. */
        void reset( const char *why );

        int step( void ) const { return m_step; }
        /** The coarsest step this match still allows; a step that bought nothing lowers it. */
        int ceiling( void ) const { return m_ceiling; }

        /** How much larger a model's share of the screen is read as, now: 1.0 draws the level the camera asks
         * for, and a step walks this up rather than jumping, so a change is a few pictures of models getting
         * coarser instead of one picture of every model switching level at once. */
        double model_area_scale( void ) const { return m_area_scale; }

        /** The area scale a step stands at, before the ramp. */
        static double step_area_scale( int step );

        /** The load now, as a multiple of the interval this run asked for: 1.0 is a picture on its slot. */
        double load( void ) const { return m_load; }

        /** The crowd now, smoothed, and the crowd this machine was last seen to carry comfortably at the step
         * it is drawn with: the two numbers the crowd rules compare.  The capacity is 0 until the picture has
         * been comfortable once, and it is kept per step - a machine carries more objects at a coarser step. */
        double crowd( void ) const { return m_crowd; }
        double crowd_capacity( void ) const { return m_capacity[ m_step ]; }
        /** The same for any step: what the way up asks about the step above this one. */
        double crowd_capacity( int step ) const
        { return step >= 0 && step < ADAPTIVE_DETAIL_STEPS ? m_capacity[ step ] : 0.0; }
        /** Whether the crowd is past what this machine carries at the step it is drawn with. */
        bool crowded( void ) const;

        /** The smoothing and the timers, exposed for the tests that prove the ladder and its dwell. */
        double smoothed_pass_ms( void ) const { return m_pass_ewma_ms; }
        double smoothed_interval_ms( void ) const { return m_interval_ewma_ms; }
        double since_change_ms( void ) const { return m_since_change_ms; }
        /** The wait a step up needs now: it doubles every time a step up has to be undone, so a machine that
         * can only just not afford the detail is asked less and less often. */
        double up_dwell_ms( void ) const { return m_up_dwell_ms; }
        double clock_ms( void ) const { return m_now_ms; }
        double budget_ms( void ) const { return m_budget_ms; }
        /** How much real time the last picture took: what every dwell below is measured in.  It is the
         * pacer's monotonic interval, clamped to the sample ceiling, never the simulation's clock. */
        double elapsed_ms( void ) const { return m_elapsed_ms; }
        double pass_ms( void ) const { return m_pass_ms; }
        double interval_ms( void ) const { return m_interval_ms; }
        /** False when the pacer measured no pass for this picture (an uncapped run): the pass rules are then
         * not applied, because a pass nobody measured is not a pass. */
        bool pass_measured( void ) const { return m_have_pass; }

        /** Why the detail last moved, or why it is where it is: a short code, not a sentence, so a log line
         * stays greppable.  Codes: start, frame_over_budget, pass_has_no_room, recovered,
         * step_up_did_not_hold, step_bought_nothing, held_no_budget, invalid_sample, paused,
         * loading, shell, display_reset. */
        const char *trigger( void ) const { return m_trigger; }

        /** How the step last taken is doing: none, running, kept, retracted. */
        const char *trial( void ) const { return m_trial_name; }
        /** What the last finished trial measured: the fraction of the frame time the step took away. */
        double trial_gain( void ) const { return m_trial_gain; }

        /** The steps refused in this match, one bit per step number (0 for none, bit n for step n). */
        unsigned int rejected_steps( void ) const { return m_rejected; }

        /** Where a step up stands: idle (at the player's own detail), waiting (counting headroom for the next
         * step), probe (a step up is being proven), backed_off (a step up failed and the wait has doubled). */
        const char *recovery( void ) const { return m_recovery; }

        /** The backend name the log reports, set by the display; NULL is reported as "unknown". */
        void set_backend( const char *name ) { m_backend = name != NULL && name[0] != 0 ? name : NULL; }

        /** The decision a log line reports: step_down, step_up, rejected, held, reset - never a guess at what
         * the game is doing, only what this domain decided. */
        const char *decision_name( void ) const;

        /** One line for the log, in key=value form, at most `size` bytes: which step, what it draws with, what
         * the picture is doing, and how the last decision is being judged. */
        void describe( char *out, size_t size ) const;

        private:
        double work_ms( void ) const;   ///< what the picture cost: the pass, or the interval when that is worse
        bool crowded_at( int step ) const;
        /** `prediction` is a step the crowd asked for: taken before the picture missed anything, so it is not
         * put on trial and it does not double the wait before a step up. */
        void step_down( const char *trigger, bool prediction );
        void step_up( void );
        void ramp( void );
        void refresh_recovery( void );

        int m_step;
        int m_ceiling;
        double m_area_scale;
        double m_load;
        unsigned int m_rejected;

        double m_now_ms;
        double m_since_change_ms;
        double m_over_ms;               ///< how long the picture has been missing its slot
        double m_under_ms;              ///< how long it has had room to spare

        double m_budget_ms;
        double m_elapsed_ms;            ///< the real time the last picture took, which the dwells count
        double m_pass_ms;
        double m_interval_ms;
        bool m_have_pass;

        double m_pass_ewma_ms;
        double m_interval_ewma_ms;
        double m_raw_work_ewma_ms;      ///< the same picture unclamped: what the trial compares, since a cap that
                                        ///< bounds a hitch would also hide the difference between two overloads

        bool m_crowd_known;             ///< a scene handed the crowd over; without it none of the crowd rules run
        int m_crowd_raw;                ///< what the last note_crowd said
        double m_crowd;                 ///< the same, smoothed
        double m_capacity[ ADAPTIVE_DETAIL_STEPS ];     ///< the crowd carried with room to spare, per step
        double m_crowd_ms;              ///< how long the crowd has been past the capacity with the slot nearly spent
        double m_stable_crowd;          ///< the crowd the current run of a settled, comfortable picture was drawn with
        double m_stable_ms;             ///< how long that run has lasted

        double m_up_dwell_ms;           ///< how long a step up must be earned for; doubles when one fails
        bool m_probe;                   ///< the last change was a step up, and it has not proved itself yet

        double m_trial_end_ms;          ///< 0 when no step is on trial
        int m_trial_from;               ///< the step the trial stepped down from
        double m_trial_work_ms;         ///< what the picture cost when the trial started
        double m_trial_gain;
        const char *m_trial_name;

        const char *m_trigger;
        const char *m_recovery;
        const char *m_backend;
};

}       // namespace zh_adaptive_detail

/* The engine's one instance: the display feeds it every picture and the scene reads the step. */
zh_adaptive_detail::AdaptiveDetailGovernor &AdaptiveDetail_Engine( void );

/** The objects the last picture left on screen, before the picture's own numbers: the leading measure. */
void AdaptiveDetail_NoteCrowd( int drawn );

/** One picture's three numbers, and the log line a change of step writes. */
void AdaptiveDetail_NotePicture( double pass_ms, double interval_ms, double budget_ms );

/** A picture the player is not watching: a paused match, a map loading, the shell map. */
void AdaptiveDetail_Suspend( const char *why );

/** Back to the player's own detail: a new match, a map load, a display made again. */
void AdaptiveDetail_Reset( const char *why );

/** Where the change-of-step line goes; the engine passes its DEBUG_LOG.  NULL keeps it silent. */
void AdaptiveDetail_SetLog( void (*log)( const char *line ) );

/** The renderer this build contains, named in the log line.  NULL reports "unknown". */
void AdaptiveDetail_SetBackend( const char *name );

/** Whether the governor runs at all: ZH_ADAPTIVE_DETAIL=0 (or the older ZH_DETAIL_SCALE=0) restores
 * "the player decides". */
bool AdaptiveDetail_Enabled( void );

/** The switch's rule, without the environment: `value` is ZH_ADAPTIVE_DETAIL and `legacy` is
 * ZH_DETAIL_SCALE.  "0" in either disables; anything else, including NULL, leaves it on. */
bool AdaptiveDetail_EnabledForEnvironment( const char *value, const char *legacy );
