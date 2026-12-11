package com.backend.finledger.zatca.qr;

import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Generates and decodes ZATCA Phase 2 Base64 TLV QR payloads (Tags 1–9),
 * using UTF-8 byte lengths so Arabic seller/buyer strings encode accurately.
 */
@Service
public class ZatcaTlvQrGenerator {

    public record TlvQrInput(
            String sellerName,
            String vatNumber,
            String timestampIso,
            String invoiceTotalWithVat,
            String vatTotal,
            String xmlHashBase64,
            String ecdsaSignatureBase64,
            byte[] ecdsaPublicKey,
            byte[] zatcaCaSignature,
            boolean simplifiedInvoice
    ) {}

    /**
     * Generates a Base64-encoded TLV QR payload containing Tags 1–8 for all invoices,
     * plus Tag 9 (ZATCA CA signature from CSID certificate) for Simplified B2C invoices/notes.
     */
    public String generateQrBase64(TlvQrInput input) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeUtf8Tag(out, 1, input.sellerName());
        writeUtf8Tag(out, 2, input.vatNumber());
        writeUtf8Tag(out, 3, input.timestampIso());
        writeUtf8Tag(out, 4, input.invoiceTotalWithVat());
        writeUtf8Tag(out, 5, input.vatTotal());
        writeUtf8Tag(out, 6, input.xmlHashBase64());
        writeUtf8Tag(out, 7, input.ecdsaSignatureBase64() != null ? input.ecdsaSignatureBase64().trim() : "");
        writeBytesTag(out, 8, input.ecdsaPublicKey());

        if (input.simplifiedInvoice() && input.zatcaCaSignature() != null && input.zatcaCaSignature().length > 0) {
            writeBytesTag(out, 9, input.zatcaCaSignature());
        }
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    /**
     * Decodes a Base64 TLV QR payload into a map of Tag number -> raw bytes.
     */
    public Map<Integer, byte[]> decodeTlv(String base64Qr) {
        byte[] data = Base64.getDecoder().decode(base64Qr);
        Map<Integer, byte[]> result = new LinkedHashMap<>();
        int idx = 0;
        while (idx < data.length) {
            int tag = data[idx++] & 0xFF;
            if (idx >= data.length) {
                throw new IllegalArgumentException("Truncated TLV length at tag " + tag);
            }
            int len = data[idx++] & 0xFF;
            if (idx + len > data.length) {
                throw new IllegalArgumentException("Truncated TLV value at tag " + tag);
            }
            byte[] val = new byte[len];
            System.arraycopy(data, idx, val, 0, len);
            idx += len;
            result.put(tag, val);
        }
        return result;
    }

    private static void writeUtf8Tag(ByteArrayOutputStream out, int tag, String value) {
        byte[] bytes = (value != null ? value : "").getBytes(StandardCharsets.UTF_8);
        writeBytesTag(out, tag, bytes);
    }

    private static void writeBytesTag(ByteArrayOutputStream out, int tag, byte[] value) {
        byte[] bytes = value != null ? value : new byte[0];
        if (bytes.length > 255) {
            throw new IllegalArgumentException("TLV tag " + tag + " exceeds 255 bytes (" + bytes.length + ")");
        }
        out.write(tag & 0xFF);
        out.write(bytes.length & 0xFF);
        out.writeBytes(bytes);
    }
}
