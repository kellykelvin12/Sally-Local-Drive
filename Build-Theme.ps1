$ErrorActionPreference="Stop"
Set-Location $PSScriptRoot
$ffmpeg=(Get-Command ffmpeg.exe).Source
$license=Join-Path (Split-Path (Split-Path $ffmpeg -Parent) -Parent) 'LICENSE'
$ocr=Join-Path $env:ProgramFiles 'Tesseract-OCR'
python -m PyInstaller --add-data "$ocr/tesseract.exe:ocr" --add-data "$ocr/*.dll:ocr" --add-data "$ocr/tessdata/eng.traineddata:ocr/tessdata" --distpath build/theme-release --onefile --windowed --noconfirm --noupx --name "Sally Local Drive" --icon "app/src/main/res/drawable-nodpi/drive_mark.png" --add-data "app/src/main/res/drawable-nodpi/drive_mark.png:app/src/main/res/drawable-nodpi" --workpath build/desktop --specpath . --add-data "models:models" --add-data "templates:templates" --add-data "app/src/main/res/drawable-nodpi/sally.png:app/src/main/res/drawable-nodpi" --add-data "app/src/main/res/raw/sally_details.txt:app/src/main/res/raw" --add-data "windows/demo.mp4:windows" --add-data "${license}:ffmpeg-license" --add-binary "${ffmpeg}:." --exclude-module torch --exclude-module torchvision --exclude-module matplotlib --exclude-module pandas --exclude-module scipy --exclude-module IPython --exclude-module pytest --exclude-module tensorflow --exclude-module PyQt5 --exclude-module PySide6 --exclude-module jupyter --exclude-module sklearn --exclude-module PIL.ImageQt --exclude-module setuptools --exclude-module numba --exclude-module onnxruntime desktop_receiver.py
if($LASTEXITCODE -ne 0){throw 'Packaging failed.'}

