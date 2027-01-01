#pragma once

#include <cstdint>
#include <cstdio>
#include <fstream>
#include <optional>
#include <string>
#include <string_view>
#include <vector>

// Decrypt one SELF file to an explicit output path, RPCS3's
// Utilities > Decrypt PS3 Binaries for a single file.
//
// The rules around the decrypt step live here, apart from the core, so
// they can be tested on a host with a fake decrypt step
// (android/tests/decrypt_binary_test.cpp): refuse a file that is not a
// SELF before decrypting, never leave a partial output, and name every
// failure instead of returning a bare false. The decrypt step itself is
// the core's decrypt_self, handed in by _armsx3_decryptBinary.
namespace armsx3::decrypt_binary
{
	// Result codes. Keep in step with DecryptBinarySection.kt.
	inline constexpr int success = 0;
	inline constexpr int unknown_magic = 1;
	// Corrupt SELF, or licence-locked and needing its KLIC: decrypt_self
	// reports both the same way, so they share one named failure.
	inline constexpr int decrypt_failed = 2;
	inline constexpr int write_failed = 3;
	inline constexpr int input_unreadable = 4;

	// decrypt(input_path) returns the decrypted ELF bytes, or nothing.
	template <typename Decrypt>
	int run(std::string_view input_path, std::string_view output_path, Decrypt&& decrypt)
	{
		if (input_path.empty() || output_path.empty() || input_path == output_path)
		{
			return write_failed;
		}

		std::ifstream in{std::string(input_path), std::ios::binary};
		if (!in)
		{
			return input_unreadable;
		}

		// SELF magic, checked here so a non-SELF never reaches
		// decrypt_self, whose non-SELF path answers a different question
		// (whether the booted game is an unsigned ELF).
		char magic[4] = {};
		if (!in.read(magic, sizeof(magic)) || magic[0] != 'S' || magic[1] != 'C' || magic[2] != 'E' || magic[3] != '\0')
		{
			return unknown_magic;
		}
		in.close();

		const std::optional<std::vector<std::uint8_t>> elf = decrypt(input_path);
		if (!elf || elf->empty())
		{
			return decrypt_failed;
		}

		// Pending file then rename, so a failure midway leaves any
		// previous output as it was and never a partial ELF.
		const std::string pending = std::string(output_path) + ".pending";
		{
			std::ofstream out{pending, std::ios::binary | std::ios::trunc};
			if (!out)
			{
				return write_failed;
			}
			out.write(reinterpret_cast<const char*>(elf->data()), static_cast<std::streamsize>(elf->size()));
			out.flush();
			if (!out)
			{
				out.close();
				std::remove(pending.c_str());
				return write_failed;
			}
		}

		if (std::rename(pending.c_str(), std::string(output_path).c_str()) != 0)
		{
			std::remove(pending.c_str());
			return write_failed;
		}

		return success;
	}
}
