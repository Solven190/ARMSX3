// Synthetic host test for src/decrypt_binary.h. No game files, no keys:
// the decrypt step is a fake, so this proves the refusal and write rules
// around it, not SELF decryption itself (that is the core's, proven on
// device with the owner's own file).
//
// Build and run from the repository root:
//   g++ -std=c++17 -Wall -Wextra -Werror -I android/src
//       android/tests/decrypt_binary_test.cpp -o /tmp/decrypt_binary_test
//   /tmp/decrypt_binary_test

#include "decrypt_binary.h"

#include <cstdio>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <optional>
#include <string>
#include <vector>

namespace
{
	int failures = 0;

	void check(bool ok, const char* name)
	{
		std::cout << (ok ? "ok   " : "FAIL ") << name << '\n';
		if (!ok)
		{
			failures++;
		}
	}

	void write_file(const std::filesystem::path& path, const std::string& bytes)
	{
		std::ofstream out(path, std::ios::binary | std::ios::trunc);
		out << bytes;
	}

	std::string read_file(const std::filesystem::path& path)
	{
		std::ifstream in(path, std::ios::binary);
		return std::string(std::istreambuf_iterator<char>(in), std::istreambuf_iterator<char>());
	}

	// Fake decrypt: succeeds with fixed bytes, like a decrypted ELF.
	auto fake_ok = [](std::string_view) -> std::optional<std::vector<std::uint8_t>>
	{
		return std::vector<std::uint8_t>{0x7f, 'E', 'L', 'F', 2, 1, 1, 0};
	};

	// Fake decrypt: fails, like a corrupt or licence-locked SELF.
	auto fake_fail = [](std::string_view) -> std::optional<std::vector<std::uint8_t>>
	{
		return std::nullopt;
	};
}

int main()
{
	using namespace armsx3::decrypt_binary;

	const std::filesystem::path dir = std::filesystem::temp_directory_path() / "armsx3_decrypt_binary_test";
	std::filesystem::remove_all(dir);
	std::filesystem::create_directories(dir);

	const auto self = dir / "EBOOT.BIN";
	const auto elf = dir / "EBOOT.elf";
	write_file(self, std::string("SCE\0", 4) + "synthetic");

	// Success: exact bytes land at the output, no pending file left.
	check(run(self.string(), elf.string(), fake_ok) == success, "success code");
	check(read_file(elf) == std::string("\x7f" "ELF\x02\x01\x01\x00", 8), "success bytes exact");
	check(!std::filesystem::exists(elf.string() + ".pending"), "no pending file left");

	// Unknown magic: refused by name, decrypt never runs, no output.
	const auto not_self = dir / "notes.txt";
	const auto refused = dir / "notes.elf";
	write_file(not_self, "hello");
	bool decrypt_ran = false;
	const int magic_code = run(not_self.string(), refused.string(),
		[&](std::string_view) -> std::optional<std::vector<std::uint8_t>>
		{
			decrypt_ran = true;
			return fake_ok("");
		});
	check(magic_code == unknown_magic, "unknown magic code");
	check(!decrypt_ran, "unknown magic never reaches decrypt");
	check(!std::filesystem::exists(refused), "unknown magic leaves no output");

	// Short file: also unknown magic, no output.
	const auto short_file = dir / "short.bin";
	write_file(short_file, "SC");
	check(run(short_file.string(), refused.string(), fake_ok) == unknown_magic, "short file code");
	check(!std::filesystem::exists(refused), "short file leaves no output");

	// Corrupt or licence-locked SELF: named failure, no partial output,
	// and a previous good output is not clobbered.
	check(run(self.string(), elf.string(), fake_fail) == decrypt_failed, "decrypt failed code");
	check(read_file(elf) == std::string("\x7f" "ELF\x02\x01\x01\x00", 8), "previous output kept");
	check(!std::filesystem::exists(elf.string() + ".pending"), "failed decrypt leaves no pending");

	// Unwritable output: named failure, nothing created.
	const auto bad_out = dir / "no_such_dir" / "EBOOT.elf";
	check(run(self.string(), bad_out.string(), fake_ok) == write_failed, "write failed code");
	check(!std::filesystem::exists(bad_out), "write failure leaves no output");

	// Missing input: named failure.
	check(run((dir / "absent.bin").string(), elf.string(), fake_ok) == input_unreadable, "input unreadable code");

	// Output over the input itself: refused, input untouched.
	check(run(self.string(), self.string(), fake_ok) == write_failed, "same path refused");
	check(read_file(self) == std::string("SCE\0", 4) + "synthetic", "input untouched");

	std::filesystem::remove_all(dir);
	std::cout << (failures == 0 ? "all checks passed\n" : "checks failed\n");
	return failures == 0 ? 0 : 1;
}
