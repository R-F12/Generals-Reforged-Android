/*
**      Command & Conquer Generals Zero Hour(tm)
**      Copyright 2025 Electronic Arts Inc.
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

// FILE: online_live_check.cpp ////////////////////////////////////////////////////////////////////
// Desc:   This build's own OnlineConnection against the real service, on the wire.
//
//         Run by run_online_live_check.sh, which finds the server, builds mbedtls and this file.
//         Nothing here is part of the game and CMake does not build it: it needs the network, so it
//         is a check a person runs, not one a workflow runs on every push.  It opens one connection
//         at a time and sends a handful of lines - the greeting, a ping, and, only with --login, one
//         sign-in that is meant to be refused.
//
//         hello -> welcome is the handshake the lobby starts with, and the welcome is read the way
//         OnlinePeer reads it, so a field that moved is caught here rather than on a phone.
//
// Usage: online_live_check <host> <port> <version> [--fallback] [--login]
// Exit:  0 every check passed, 1 one failed, 2 usage.

#include "GameNetwork/Online/OnlineConnection.h"

#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <thread>
#include <vector>

namespace
{
int failures = 0;

void ok( const std::string &text )    { printf( "ok: %s\n", text.c_str() ); }
void note( const std::string &text )  { printf( "note: %s\n", text.c_str() ); }
void fail( const std::string &text )  { printf( "FAIL: %s\n", text.c_str() ); ++failures; }

long long nowMS( void )
{
	return std::chrono::duration_cast<std::chrono::milliseconds>(
		std::chrono::steady_clock::now().time_since_epoch() ).count();
}

/* OnlineHelloLine's line, field for field.  The CRCs are 0 because this check owns no install; the
   service takes the greeting and checks the version and the file list later, at the login. */
OnlineMessage helloLine( const char *version )
{
	OnlineMessage hello;
	hello.setString( "t", "hello" ).setInt( "exe", 0 ).setInt( "ini", 0 ).setString( "ver", version );
	hello.setInt( "proto", 2 );
	hello.setInt( "files", 1 );
	hello.setInt( "notice", 1 );
	hello.setInt( "speedask", 1 );
	hello.setInt( "accept", 1 );
	hello.setInt( "friends", 1 );
	hello.setInt( "teamai", 1 );
	hello.setInt( "names", 1 );
	hello.setInt( "xp", 1 );
	hello.setInt( "clan", 1 );
	hello.setString( "plat", "A" );
	return hello;
}

/* The next line of this type, or false when it does not come within ms or the connection ends. */
bool waitFor( OnlineConnection &connection, const char *type, OnlineMessage &out, int ms )
{
	const long long deadline = nowMS() + ms;
	while (nowMS() < deadline)
	{
		OnlineMessage line;
		while (connection.receive( line ))
		{
			if (line.type() == type)
			{
				out = line;
				return true;
			}
		}
		if (connection.state() == OnlineConnection::CLOSED)
			return false;
		std::this_thread::sleep_for( std::chrono::milliseconds( 20 ) );
	}
	return false;
}

/* Connect, greet, and wait for the welcome.  ms is the whole round trip, as a player waits it; why
   says what went wrong, so a caller that expects a failure can tell a refusal from a bad answer. */
bool greet( OnlineConnection &connection, const char *host, unsigned short port, unsigned short fallback,
		const char *version, OnlineMessage &welcome, long long &ms, std::string &why )
{
	const std::string where = std::string( host ) + ":" + std::to_string( port );
	const long long started = nowMS();
	if (!connection.connect( host, port, OnlineConnection::defaultRoots(), fallback ))
	{
		why = "connect " + where + ": " + connection.error();
		return false;
	}
	OnlineMessage hello = helloLine( version );
	std::string line;
	if (!hello.toLine( line ))
	{
		why = "the hello does not serialise";
		return false;
	}
	if (!connection.send( hello ))
	{
		why = "send to " + where + ": " + connection.error();
		return false;
	}
	if (!waitFor( connection, "welcome", welcome, 15000 ))
	{
		if (connection.state() == OnlineConnection::CLOSED)
		{
			why = "the connection to " + where + " ended";
			if (!connection.error().empty())
				why += ": " + connection.error();
		}
		else
		{
			why = "no welcome from " + where + " in 15 s";
		}
		return false;
	}
	ms = nowMS() - started;
	return true;
}

/* The fallback the .cpp documents: a port the network will not let through, then the next one on
   the same host.  soft makes a refusal a note - a server that does not answer on 443 is the
   server's business, and the branch itself is covered by the hard check on the service's own port. */
void checkFallback( const char *host, unsigned short fallback, const char *version, bool soft )
{
	OnlineConnection connection;
	OnlineMessage welcome;
	long long ms = 0;
	std::string why;
	// 1 is refused everywhere, so the first attempt fails on the socket and the second is the fallback
	const bool welcomed = greet( connection, host, 1, fallback, version, welcome, ms, why );
	connection.close();
	const std::string path = std::string( "a refused port, then " ) + host + ":" + std::to_string( fallback );
	if (welcomed)
		ok( path + " answers the greeting (" + std::to_string( ms ) + " ms)" );
	else if (soft)
		note( path + " did not answer (" + why + ")" );
	else
		fail( path + ": " + why );
}

/* The login path, without an account: an empty file list and a password that is wrong.  The service
   must answer with a code from its table, not drop the connection - a dropped connection is what a
   client that speaks the wrong contract sees. */
void checkLogin( OnlineConnection &connection )
{
	OnlineMessage files;
	files.setString( "t", "files" ).setInt( "seq", 0 ).setInt( "last", 1 );
	files.setStrings( "paths", std::vector<std::string>() ).setStrings( "hashes", std::vector<std::string>() );
	OnlineMessage login;
	login.setString( "t", "login" ).setString( "email", "live-check@example.invalid" )
		.setString( "pass", "not-a-password" );
	if (!connection.send( files ) || !connection.send( login ))
	{
		fail( std::string( "the login probe did not go out: " ) + connection.error() );
		return;
	}
	OnlineMessage refusal;
	if (!waitFor( connection, "auth.fail", refusal, 15000 ))
	{
		fail( std::string( "the login probe got no auth.fail: " )
			+ ( connection.error().empty() ? "no answer" : connection.error() ) );
		return;
	}
	const std::string code = refusal.getString( "code" );
	static const char *known[] = { "files", "badlogin", "expired", "badtoken", "throttled", "maintenance",
		"unavailable" };
	for (size_t i = 0; i < sizeof( known ) / sizeof( known[ 0 ] ); ++i)
	{
		if (code == known[ i ])
		{
			ok( "a wrong password is refused with auth.fail code=" + code );
			return;
		}
	}
	fail( "the refusal carries a code the client does not know: \"" + code + "\"" );
}
}

int main( int argc, char **argv )
{
	bool wantFallback = false, wantLogin = false;
	const char *positional[ 3 ] = { NULL, NULL, NULL };
	int found = 0;
	for (int i = 1; i < argc; ++i)
	{
		if (strcmp( argv[ i ], "--fallback" ) == 0)
			wantFallback = true;
		else if (strcmp( argv[ i ], "--login" ) == 0)
			wantLogin = true;
		else if (found < 3)
			positional[ found++ ] = argv[ i ];
		else
			found = 4;
	}
	if (found != 3)
	{
		fprintf( stderr, "usage: %s <host> <port> <version> [--fallback] [--login]\n", argv[ 0 ] );
		return 2;
	}
	const char *host = positional[ 0 ];
	const unsigned short port = (unsigned short)atoi( positional[ 1 ] );
	const char *version = positional[ 2 ];
	if (port == 0)
	{
		fprintf( stderr, "%s: \"%s\" is not a port\n", argv[ 0 ], positional[ 1 ] );
		return 2;
	}

	printf( "host %s port %d version %s\n", host, (int)port, version );

	OnlineConnection connection;
	OnlineMessage welcome;
	long long ms = 0;
	std::string why;
	if (greet( connection, host, port, OnlineConnection::FALLBACK_PORT, version, welcome, ms, why ))
	{
		const long long relayPort = welcome.getInt( "relayPort" );
		std::string summary = "welcome in " + std::to_string( ms ) + " ms";
		OnlineMessage server;
		if (welcome.getObject( "server", server ) && !server.getString( "name" ).empty())
			summary += ", server \"" + server.getString( "name" ) + "\"";
		OnlineMessage counts;
		if (welcome.getObject( "counts", counts ))
			summary += ", " + std::to_string( counts.getInt( "players" ) ) + " players, "
				+ std::to_string( counts.getInt( "games" ) ) + " games";
		ok( summary );
		if (relayPort >= 1 && relayPort <= 65535)
			ok( "the welcome names the match relay: " + std::to_string( relayPort ) );
		else
			fail( "the welcome names no usable relayPort (" + std::to_string( relayPort ) + ")" );
		if (welcome.getString( "config" ).find( "<QMMaps>" ) != std::string::npos)
			ok( "the welcome carries the Quick Match map list" );
		else
			note( "the welcome carries no <QMMaps> section" );
		if (welcome.has( "names" ) || welcome.has( "xp" ) || welcome.has( "friends" ))
			ok( "the welcome echoes the features the hello asked for" );
		else
			note( "the welcome echoes none of names/xp/friends" );

		const long long pingStarted = nowMS();
		OnlineMessage ping, pong;
		ping.setString( "t", "ping" ).setInt( "n", 1 );
		if (!connection.send( ping ))
			fail( std::string( "ping: " ) + connection.error() );
		else if (!waitFor( connection, "pong", pong, 10000 ))
			fail( "no pong in 10 s" );
		else if (pong.getInt( "n", -1 ) != 1)
			fail( "the pong does not carry our number back" );
		else
			ok( "ping -> pong in " + std::to_string( nowMS() - pingStarted ) + " ms" );

		if (wantLogin)
			checkLogin( connection );
	}
	else
	{
		fail( why );
	}
	if (connection.droppedLines() != 0)
		fail( std::to_string( connection.droppedLines() ) + " line(s) the reader refused" );
	connection.close();

	checkFallback( host, port, version, false );
	if (wantFallback)
		checkFallback( host, OnlineConnection::FALLBACK_PORT, version, true );

	if (failures != 0)
	{
		printf( "%d check(s) failed\n", failures );
		return 1;
	}
	printf( "OK the service answers this build's own client\n" );
	return 0;
}
