import sys
import wave

path = sys.argv[1]
with wave.open(path, "rb") as recording:
    parameters = recording.getparams()
    if parameters.sampwidth != 2:
        raise ValueError("Expected the signed 16-bit Miqat notification tone")
    silence = bytes(parameters.nframes * parameters.nchannels * parameters.sampwidth)

with wave.open(path, "wb") as recording:
    recording.setparams(parameters)
    recording.writeframes(silence)
