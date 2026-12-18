"""Convert Flowseal 2.0.0 UDP sample data (not executables) to a build header."""
from pathlib import Path
import hashlib
import sys

samples = {
    'quic_initial_www_google_com.bin': ('quic_sample', 'f4589c57749f956bb30538197a521d7005f8b0a8723b4707e72405e51ddac50a'),
    'ACTIVE_DISCORD_UDP.bin': ('voice_sample', '2fe18b3bd20807d36704d0b072092ee49ae84edca907a4420ab9a0f0f28fddcf'),
}

data_dir = Path(__file__).resolve().parents[1] / 'native/hev/data'
lines = []
for name, (identifier, digest) in samples.items():
    data = (data_dir / name).read_bytes()
    if len(data) != 1200 or hashlib.sha256(data).hexdigest() != digest:
        raise SystemExit(f'Unexpected UDP sample: {name}')
    lines.append(f'static const unsigned char {identifier}[] = {{')
    for start in range(0, len(data), 16):
        lines.append('    ' + ', '.join(f'0x{x:02x}' for x in data[start:start+16]) + ',')
    lines.append('};')
Path(sys.argv[1]).write_text('\n'.join(lines) + '\n', encoding='ascii')
