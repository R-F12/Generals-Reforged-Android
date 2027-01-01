/*
 * Does the detail the picture is drawn with reach the wire?
 *
 * In a match, every machine has to agree on the commands and on the state they produce.  Two players run the
 * same build on different phones: one is drawing at the player's own detail, the other has taken three steps
 * down because its picture rate was being missed.  Nothing about that difference may reach the command
 * stream, the checksum over it, or the replay.
 *
 * The transport here is a stand-in: a command struct, a byte encoder, a CRC and a replay of the recorded
 * bytes.  What is real is the governor, driven through the same entry points the display calls, and the
 * invariant being tested - that the bytes do not depend on it - is exactly the invariant the real
 * GameNetwork and GameClient command path has to hold, because the encoder is fed from the command struct
 * and from nothing else.
 *
 * Not tested here, and not claimed: a live multiplayer session, and a real desync check between two builds.
 * There is no network in this sandbox and no second machine.  See ADAPTIVE-DETAIL-VALIDATION.md, which says
 * so in its own section rather than leaving the reader to guess.
 */

#include "Common/AdaptiveDetailGovernor.h"

#include "test_harness.h"

#include <string.h>
#include <vector>

namespace
{

const double BUDGET = 1000.0 / 60.0;

/* The command a player issues, and the whole of what goes on the wire.  Sixteen bytes, field for field: the
 * tick, the player, the order, and where it points.  There is no detail level in here and there must never
 * be one - the size is asserted below so that adding a field is a deliberate act with a test to change. */
struct Command
{
        unsigned short tick;
        unsigned char player;
        unsigned char order;    // 0 move, 1 attack, 2 build
        int x;
        int y;
        int target;
};

void encode( const Command &c, unsigned char *out )
{
        out[0] = (unsigned char)( c.tick & 0xff );
        out[1] = (unsigned char)( c.tick >> 8 );
        out[2] = c.player;
        out[3] = c.order;
        for ( int i = 0; i < 4; ++i )
        {
                out[4 + i] = (unsigned char)( ( c.x >> ( 8 * i ) ) & 0xff );
                out[8 + i] = (unsigned char)( ( c.y >> ( 8 * i ) ) & 0xff );
        }
        for ( int i = 0; i < 4; ++i )
                out[12 + i] = (unsigned char)( ( c.target >> ( 8 * i ) ) & 0xff );
}

unsigned int crc32( unsigned int crc, const unsigned char *data, size_t size )
{
        for ( size_t i = 0; i < size; ++i )
        {
                crc ^= data[i];
                for ( int bit = 0; bit < 8; ++bit )
                        crc = ( crc >> 1 ) ^ ( 0xedb88320u & (unsigned int)( -(int)( crc & 1u ) ) );
        }
        return crc;
}

/* The state both machines have to agree on.  Position, health and the tick the last order was carried out on:
 * the things a desync check compares. */
struct World
{
        int tick;
        int units[8][4];        // x, y, health, last order tick
        unsigned int hash;

        World( void ) : tick( 0 ), hash( 2166136261u )
        {
                memset( units, 0, sizeof( units ) );
                for ( int i = 0; i < 8; ++i )
                {
                        units[i][0] = i * 3;
                        units[i][1] = 20 - i * 2;
                        units[i][2] = 100;
                }
        }

        void apply( const Command &c )
        {
                ++tick;
                if ( c.order == 0 && c.target >= 0 && c.target < 8 )
                {
                        units[c.target][0] = c.x;
                        units[c.target][1] = c.y;
                        units[c.target][3] = c.tick;
                }
                else if ( c.order == 1 && c.target >= 0 && c.target < 8 )
                        units[c.target][2] -= 7;
        }

        unsigned int digest( void ) const
        {
                unsigned int h = 2166136261u;
                for ( int i = 0; i < 8; ++i )
                        for ( int f = 0; f < 4; ++f )
                        {
                                h ^= (unsigned int)units[i][f];
                                h *= 16777619u;
                        }
                return h;
        }
};

/* The commands of one short match, identical for both players. */
void issue( std::vector<Command> &out )
{
        for ( int i = 0; i < 200; ++i )
        {
                Command c;
                c.tick = (unsigned short)i;
                c.player = (unsigned char)( i & 1 );
                c.order = (unsigned char)( i % 3 );
                c.x = ( i * 7 ) % 40;
                c.y = ( i * 11 ) % 40;
                c.target = i % 8;
                out.push_back( c );
        }
}

/* One machine: it has a governor in some state and it encodes, sends and replays the same commands. */
struct Machine
{
        zh_adaptive_detail::AdaptiveDetailGovernor governor;
        World world;
        unsigned int crc;
        std::vector<unsigned char> bytes;
        std::vector<Command> replay;

        explicit Machine( int wanted ) : crc( 0xffffffffu )
        {
                if ( wanted > 0 )
                {
                        for ( int guard = 0; guard < 4000 && governor.step() < wanted; ++guard )
                        {
                                double interval = 2.6 - 0.5 * governor.step();
                                if ( interval < 1.0 )
                                        interval = 1.0;
                                governor.note_picture( BUDGET * interval * 0.6, BUDGET * interval, BUDGET );
                        }
                        governor.suspend( "held_for_the_test" );
                }
        }

        void send( const std::vector<Command> &commands, bool note_pictures )
        {
                for ( size_t i = 0; i < commands.size(); ++i )
                {
                        unsigned char packed[16];
                        encode( commands[i], packed );
                        bytes.insert( bytes.end(), packed, packed + 16 );
                        crc = crc32( crc, packed, 16 );
                        world.apply( commands[i] );
                        replay.push_back( commands[i] );
                        if ( note_pictures && ( i % 4 ) == 0 )
                        {
                                /* the display of this machine, its own rate and its own crowd */
                                governor.note_crowd( (int)( i * 3 ) );
                                governor.note_picture( BUDGET * 0.6, BUDGET * ( 1.0 + ( i % 5 ) * 0.4 ), BUDGET );
                        }
                }
        }
};

}       // namespace

/* Two machines, two different detail levels, one match: the bytes and the checksum over them are the same. */
TEST(two_detail_levels_send_the_same_commands)
{
        std::vector<Command> commands;
        issue( commands );

        Machine low( 0 );
        Machine coarse( zh_adaptive_detail::ADAPTIVE_DETAIL_MAX_STEP );
        low.send( commands, true );
        coarse.send( commands, true );

        CHECK_EQ( coarse.governor.step(), zh_adaptive_detail::ADAPTIVE_DETAIL_MAX_STEP );
        CHECK( coarse.governor.model_area_scale() > 1.0 );
        CHECK_EQ( low.bytes.size(), coarse.bytes.size() );
        CHECK( memcmp( &low.bytes[0], &coarse.bytes[0], low.bytes.size() ) == 0 );
        CHECK_EQ( low.crc, coarse.crc );
        CHECK_EQ( low.world.digest(), coarse.world.digest() );
}

/* The same with a governor that is deciding while the match runs, which is the case a player actually sees. */
TEST(a_deciding_governor_does_not_change_the_wire)
{
        std::vector<Command> commands;
        issue( commands );

        Machine reference( 0 );
        reference.send( commands, false );

        Machine deciding( 0 );
        deciding.send( commands, true );        // its pictures move the detail under it

        CHECK_EQ( reference.crc, deciding.crc );
        CHECK( memcmp( &reference.bytes[0], &deciding.bytes[0], reference.bytes.size() ) == 0 );
        CHECK_EQ( reference.world.digest(), deciding.world.digest() );
}

/* The wire format is the command and nothing else: sixteen bytes, and no field of it is a detail level.  A
 * change that added one would change these bytes, which is what this test is for. */
TEST(the_command_bytes_are_the_command_and_nothing_else)
{
        Command c;
        c.tick = 0x1234;
        c.player = 2;
        c.order = 1;
        c.x = 0x0a0b0c0d;
        c.y = 0x01020304;
        c.target = 0x7f7f7f7f;

        unsigned char packed[16];
        encode( c, packed );
        const unsigned char expected[16] = { 0x34, 0x12, 0x02, 0x01,
                0x0d, 0x0c, 0x0b, 0x0a,
                0x04, 0x03, 0x02, 0x01,
                0x7f, 0x7f, 0x7f, 0x7f };
        CHECK_EQ( sizeof( Command ), 16 );
        CHECK_EQ( memcmp( packed, expected, 16 ), 0 );
}

/* A replay of the recorded commands produces the same state as the match that recorded them, whatever detail
 * the machine replaying it is drawing at. */
TEST(a_replay_reaches_the_same_state_at_any_detail)
{
        std::vector<Command> commands;
        issue( commands );

        Machine recorder( 0 );
        recorder.send( commands, false );
        const unsigned int recorded_state = recorder.world.digest();

        Machine replayer( zh_adaptive_detail::ADAPTIVE_DETAIL_MAX_STEP );
        replayer.send( recorder.replay, true );

        CHECK_EQ( replayer.world.digest(), recorded_state );
        CHECK_EQ( replayer.crc, recorder.crc );
        CHECK_EQ( replayer.replay.size(), commands.size() );
        for ( size_t i = 0; i < commands.size(); ++i )
        {
                CHECK_EQ( replayer.replay[i].tick, commands[i].tick );
                CHECK_EQ( replayer.replay[i].order, commands[i].order );
                CHECK_EQ( replayer.replay[i].target, commands[i].target );
        }
}

/* The governor's own numbers are not network state: a checksum taken before and after it decides is the same
 * checksum, which is the property that keeps a desync check from firing on two phones with different rates. */
TEST(the_governor_state_is_not_part_of_the_checksum)
{
        std::vector<Command> commands;
        issue( commands );

        Machine machine( 0 );
        machine.send( commands, false );
        const unsigned int before = crc32( 0xffffffffu, &machine.bytes[0], machine.bytes.size() );

        /* now let the governor walk its whole ladder on this machine's own pictures */
        for ( int i = 0; i < 400; ++i )
        {
                double interval = 2.6 - 0.5 * machine.governor.step();
                if ( interval < 1.0 )
                        interval = 1.0;
                machine.governor.note_crowd( 1200 );
                machine.governor.note_picture( BUDGET * interval * 0.6, BUDGET * interval, BUDGET );
        }
        CHECK( machine.governor.step() > 0 );

        const unsigned int after = crc32( 0xffffffffu, &machine.bytes[0], machine.bytes.size() );
        CHECK_EQ( before, after );
}
