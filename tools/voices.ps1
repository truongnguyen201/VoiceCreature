Add-Type -AssemblyName System.Speech
$fmt=New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(44100,[System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen,[System.Speech.AudioFormat.AudioChannel]::Mono)
foreach($p in @(@('male','Microsoft David Desktop','Hello little one, are you in there?'),@('female','Microsoft Zira Desktop','Hello little one, are you in there?'),@('female2','Microsoft Zira Desktop','Good night, I will see you tomorrow'))){
 $s=New-Object System.Speech.Synthesis.SpeechSynthesizer; $s.SelectVoice($p[1]); $s.SetOutputToWaveFile("$PSScriptRoot\voices\$($p[0]).wav",$fmt); $s.Speak($p[2]); $s.Dispose() }
