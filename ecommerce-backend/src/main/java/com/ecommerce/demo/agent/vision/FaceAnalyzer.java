package com.ecommerce.demo.agent.vision;

import org.springframework.stereotype.Service;

@Service
public class FaceAnalyzer {

    public enum FaceShape {
        OVAL, ROUND, SQUARE,
        RECTANGLE, DIAMOND, HEART
    }

    public FaceShape determineFaceShape(float[] landmarks) {
        /*
         * In a real MediaPipe 478-point mesh, indices match specific facial features.
         * For example:
         * Index 234 is the Left Cheek Edge
         * Index 454 is the Right Cheek Edge
         * Index 10 is the Top of the Forehead
         * Index 152 is the Bottom of the Chin
         * 
         * We would extract the (X, Y) coordinates from the float[] array and calculate
         * the euclidean distance between them.
         */

        // In MediaPipe ONNX, the float array is flat: [x1, y1, z1, x2, y2, z2, ...]
        
        // 1. Get Forehead (Top) Coordinates (Index 10)
        float foreheadX = landmarks[10 * 3];
        float foreheadY = landmarks[(10 * 3) + 1];
        
        // 2. Get Chin (Bottom) Coordinates (Index 152)
        float chinX = landmarks[152 * 3];
        float chinY = landmarks[(152 * 3) + 1];
        
        // 3. Get Left Cheek Coordinates (Index 234)
        float leftCheekX = landmarks[234 * 3];
        float leftCheekY = landmarks[(234 * 3) + 1];
        
        // 4. Get Right Cheek Coordinates (Index 454)
        float rightCheekX = landmarks[454 * 3];
        float rightCheekY = landmarks[(454 * 3) + 1];

        // 5. Get Jaw Coordinates (Index 132 and 361)
        float leftJawX = landmarks[132 * 3];
        float leftJawY = landmarks[(132 * 3) + 1];
        float rightJawX = landmarks[361 * 3];
        float rightJawY = landmarks[(361 * 3) + 1];

        // ACTUAL MATH: Calculate the Euclidean Distance between the points
        float faceHeight = (float) Math.sqrt(Math.pow(chinX - foreheadX, 2) + Math.pow(chinY - foreheadY, 2));
        float faceWidth = (float) Math.sqrt(Math.pow(rightCheekX - leftCheekX, 2) + Math.pow(rightCheekY - leftCheekY, 2));
        float jawWidth = (float) Math.sqrt(Math.pow(rightJawX - leftJawX, 2) + Math.pow(rightJawY - leftJawY, 2));

        // 1. Calculate the Height-to-width Ratio
        float ratio = faceHeight / faceWidth;
        
        System.out.println("====== ONNX RAW MEASUREMENTS ======");
        System.out.println("Height: " + faceHeight);
        System.out.println("Width: " + faceWidth);
        System.out.println("Jaw: " + jawWidth);
        System.out.println("Ratio (H/W): " + ratio);
        System.out.println("===================================");

        // 2. Strict Mathemetical Classification
        // NOTE: Restored to Realistic Human Proportions! 
        // Real faces have actual hairlines and shadows for the AI to track perfectly.
        if (ratio >= 1.35f) {
            System.out.println("🧮 Math Result: Face is noticeably longer than it is wide -> OVAL");
            return FaceShape.OVAL;
        } else if (ratio >= 1.25f && ratio < 1.35f) {
            System.out.println("🧮 Math Result: Face is proportional -> RECTANGLE");
            return FaceShape.RECTANGLE;
        } else if (jawWidth > (faceWidth * 0.96f)) {
            System.out.println("🧮 Math Result: Face is short and jaw is extremely wide -> SQUARE");
            return FaceShape.SQUARE;
        } else {
            System.out.println("🧮 Math Result: Face is short and jaw is curved -> ROUND");
            return FaceShape.ROUND;
        }
    }

}
