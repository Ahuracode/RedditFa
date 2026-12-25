#!/usr/bin/env bash
#
# اسکریپت تبدیل مدل ترجمه انگلیسی-فارسی به فرمت GGUF
# --------------------------------------------------------------------------
# این اسکریپت مراحل زیر را انجام می‌دهد:
#   ۱. کلون کردن ریپازیتوری llama.cpp (در صورت عدم وجود)
#   ۲. دانلود مدل Sheikhaei/llama-3.2-1b-english-persian-translator از HuggingFace
#   ۳. تبدیل فایل‌های safetensors به فرمت GGUF با دقت FP16
#   ۴. کوانتیزه کردن مدل به فرمت Q4_K_M با استفاده از llama-quantize
#   ۵. تولید هش SHA-256 از فایل نهایی خروجی
#
# خروجی نهایی در پوشه‌ی "models" ذخیره می‌شود.
# --------------------------------------------------------------------------

# رفتار اسکریپت: در صورت بروز خطا در هر مرحله، اجرا متوقف شود
set -e

# --------------------------------------------------------------------------
# ۰. تنظیمات و متغیرهای اولیه
# --------------------------------------------------------------------------

# پوشه‌ی اصلی پروژه (بر اساس محل اسکریپت)
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(dirname "$SCRIPT_DIR")"

# پوشه‌هایی که در حین فرآیند ساخته می‌شوند
LLAMACPP_DIR="$PROJECT_DIR/llama.cpp"                     # پوشه‌ی منبع llama.cpp
MODEL_CACHE_DIR="$PROJECT_DIR/models/hf_cache"            # محل دانلود مدل از HuggingFace
OUTPUT_DIR="$PROJECT_DIR/models"                          # پوشه‌ی خروجی نهایی

# نام‌های فایل‌های خروجی
MODEL_ID="Sheikhaei/llama-3.2-1b-english-persian-translator"   # شناسه‌ی مدل در HuggingFace
FP16_MODEL="$OUTPUT_DIR/llama-3.2-1b-english-persian-translator-FP16.gguf"  # خروجی FP16
Q4K_M_MODEL="$OUTPUT_DIR/llama-3.2-1b-english-persian-translator-Q4_K_M.gguf" # خروجی کوانتیزه‌شده

echo "==> پوشه‌ی پروژه: $PROJECT_DIR"

# ساخت پوشه‌های لازم در صورت عدم وجود
mkdir -p "$OUTPUT_DIR"
mkdir -p "$MODEL_CACHE_DIR"

# --------------------------------------------------------------------------
# ۱. کلون کردن llama.cpp (در صورت عدم وجود)
# --------------------------------------------------------------------------
if [ ! -d "$LLAMACPP_DIR" ]; then
    echo "==> llama.cpp یافت نشد؛ در حال کلون کردن..."
    git clone https://github.com/ggerganov/llama.cpp.git "$LLAMACPP_DIR"
else
    echo "==> llama.cpp از قبل وجود دارد؛ رد شدن از کلون."
fi

# --------------------------------------------------------------------------
# ۲. ساخت ابزارهای لازم (convert_hf_to_gguf.py و llama-quantize)
# --------------------------------------------------------------------------
echo "==> ساخت ابزار llama-quantize در llama.cpp..."
# ساخته‌شدن باینری‌های llama.cpp با فعال‌سازی بلیدینگ حذف شد؛ فقط ابزار quantize ساخته می‌شود
make -C "$LLAMACPP_DIR" -j"$(nproc)" llama-quantize

# مسیر اسکریپت تبدیل (بسته به نسخه‌ی llama.cpp می‌تواند در دو مکان باشد)
CONVERT_SCRIPT="$LLAMACPP_DIR/convert_hf_to_gguf.py"
if [ ! -f "$CONVERT_SCRIPT" ]; then
    CONVERT_SCRIPT="$LLAMACPP_DIR/convert/convert_hf_to_gguf.py"
fi

# --------------------------------------------------------------------------
# ۳. دانلود مدل از HuggingFace
# --------------------------------------------------------------------------
echo "==> دانلود مدل $MODEL_ID از HuggingFace..."
# دانلود فقط فایل‌های لازم برای تبدیل (config و safetensors)
huggingface-cli download "$MODEL_ID" \
    --local-dir "$MODEL_CACHE_DIR" \
    --local-dir-use-symlinks False

# --------------------------------------------------------------------------
# ۴. تبدیل safetensors به GGUF با دقت FP16
# --------------------------------------------------------------------------
echo "==> تبدیل safetensors به GGUF با دقت FP16..."
python3 "$CONVERT_SCRIPT" "$MODEL_CACHE_DIR" \
    --outfile "$FP16_MODEL" \
    --outtype f16

if [ ! -f "$FP16_MODEL" ]; then
    echo "خطا: فایل FP16 ساخته نشد!"
    exit 1
fi
echo "==> مدل FP16 ساخته شد: $FP16_MODEL"

# --------------------------------------------------------------------------
# ۵. کوانتیزه کردن به Q4_K_M
# --------------------------------------------------------------------------
echo "==> کوانتیزه کردن به فرمت Q4_K_M..."
"$LLAMACPP_DIR/build/bin/llama-quantize" "$FP16_MODEL" "$Q4K_M_MODEL" Q4_K_M 2>/dev/null \
    || "$LLAMACPP_DIR/llama-quantize" "$FP16_MODEL" "$Q4K_M_MODEL" Q4_K_M

if [ ! -f "$Q4K_M_MODEL" ]; then
    echo "خطا: فایل کوانتیزه‌شده ساخته نشد!"
    exit 1
fi
echo "==> مدل Q4_K_M ساخته شد: $Q4K_M_MODEL"

# --------------------------------------------------------------------------
# ۶. تولید هش SHA-256 از فایل نهایی
# --------------------------------------------------------------------------
echo "==> محاسبه‌ی هش SHA-256 از فایل نهایی..."
# در صورت وجود، sum یا ابزار دارای پارامتر -a 256 را بررسی می‌کنیم
if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$Q4K_M_MODEL" | tee "$OUTPUT_DIR/llama-3.2-1b-english-persian-translator-Q4_K_M.sha256"
elif command -v shasum >/dev/null 2>&1; then
    shasum -a 256 "$Q4K_M_MODEL" | tee "$OUTPUT_DIR/llama-3.2-1b-english-persian-translator-Q4_K_M.sha256"
else
    echo "خطا: ابزار sha256sum یا shasum یافت نشد!"
    exit 1
fi

# --------------------------------------------------------------------------
# ۷. گزارش نهایی
# --------------------------------------------------------------------------
echo ""
echo "✅ فرایند تبدیل با موفقیت کامل شد!"
echo "   فایل نهایی: $Q4K_M_MODEL"
echo "   فایل هش:    ${Q4K_M_MODEL}.sha256"
echo ""
