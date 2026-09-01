package com.ecommerce.demo.order.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.springframework.stereotype.Service;

import com.ecommerce.demo.order.entity.Order;
import com.ecommerce.demo.order.entity.OrderItem;
import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;

@Service
public class InvoiceService {

    public byte[] generateInvoicePdf(Order order) throws DocumentException, IOException {

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4);

        PdfWriter.getInstance(document, out);

        document.open();

        // Title Block
        Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 20);
        Paragraph title = new Paragraph("INVOICE", titleFont);
        title.setAlignment(Element.ALIGN_CENTER);
        document.add(title);
        document.add(Chunk.NEWLINE);
        // 2. Metadata Block (Order ID, Date, Status)
        Font normalFont = FontFactory.getFont(FontFactory.HELVETICA, 12);
        document.add(new Paragraph("Order ID: #" + order.getId(), normalFont));
        String transactionId = "N/A";
        String paymentMethod = "N/A";
        if (order.getPaymentTransactions() != null && !order.getPaymentTransactions().isEmpty()) {
            com.ecommerce.demo.payment.entity.PaymentTransaction pt = order.getPaymentTransactions()
                    .get(order.getPaymentTransactions().size() - 1);
            transactionId = pt.getStripePaymentIntentId() != null ? pt.getStripePaymentIntentId() : "N/A";
            paymentMethod = pt.getPaymentMethod() != null ? pt.getPaymentMethod().name() : "N/A";
        }
        document.add(new Paragraph("Transaction ID: " + transactionId, normalFont));
        document.add(new Paragraph("Payment Method: " + paymentMethod, normalFont));
        document.add(new Paragraph("Shipping Address: " + order.getAddress(), normalFont));
        document.add(Chunk.NEWLINE);
        // 3. Items Table
        PdfPTable table = new PdfPTable(4); // 4 columns
        table.setWidthPercentage(100);
        table.setWidths(new float[] { 4f, 2f, 1f, 2f });
        // Table Headers
        Font headerFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 12);
        table.addCell(new PdfPCell(new Phrase("Product Name", headerFont)));
        table.addCell(new PdfPCell(new Phrase("Price ($)", headerFont)));
        table.addCell(new PdfPCell(new Phrase("Qty", headerFont)));
        table.addCell(new PdfPCell(new Phrase("Total ($)", headerFont)));
        // Table Rows
        for (OrderItem item : order.getItems()) {
            table.addCell(item.getProductVariantName());
            table.addCell(String.valueOf(item.getPrice()));
            table.addCell(String.valueOf(item.getQuantity()));
            table.addCell(String.valueOf(item.getTotalPrice()));
        }
        document.add(table);
        document.add(Chunk.NEWLINE);
        // 4. Totals Block
        document.add(new Paragraph("Tax Amount: $" + order.getTaxAmount(), normalFont));
        document.add(new Paragraph("Shipping Charge: $" + order.getShippingCharge(), normalFont));
        document.add(new Paragraph("Discount: -$" + order.getDiscountAmount(), normalFont));

        Font totalFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14);
        document.add(new Paragraph("GRAND TOTAL: $" + order.getTotalAmount(), totalFont));
        document.close();
        return out.toByteArray();

    }

}
