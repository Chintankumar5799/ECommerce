package com.ecommerce.demo.agent.vision;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import ai.djl.Device;
import ai.djl.ModelException;
import ai.djl.inference.Predictor;
import ai.djl.modality.cv.Image;
import ai.djl.ndarray.NDList;
import ai.djl.repository.zoo.Criteria;
import ai.djl.repository.zoo.ZooModel;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

@Service
public class ModelLoader {
    private Predictor<Image, float[]> faceLandmarkPredictor;
    private ZooModel<Image, float[]> faceLandmarkModel;

    @PostConstruct
    public void init() throws ModelException, IOException {
        // 1. Point DLJ to our downloaded pure ONNX model
        Path modelPath = Paths.get(new ClassPathResource("models/onnx/face_landmark_detector.onnx").getURI());

        // 1.5 Create a Translator to convert Image to Tensor, and Tensor to float[]
        ai.djl.translate.Translator<Image, float[]> translator = new ai.djl.translate.Translator<Image, float[]>() {
            @Override
            public NDList processInput(ai.djl.translate.TranslatorContext ctx, Image input) {
                // MediaPipe face landmarker usually expects 192x192 RGB images
                ai.djl.ndarray.NDArray array = input.toNDArray(ctx.getNDManager());
                array = ai.djl.modality.cv.util.NDImageUtils.resize(array, 192, 192);
                array = array.div(255.0f); // Normalize pixels to 0.0 - 1.0
                array = array.transpose(2, 0, 1); // Move channels to front: (C, H, W)
                return new NDList(array);
            }

            @Override
            public float[] processOutput(ai.djl.translate.TranslatorContext ctx, NDList list) {
                // The ONNX model returns multiple output tensors (e.g. face score, face mesh).
                // list.get(0) might just be a single confidence float.
                // We need to find the tensor that contains the 478 (or 468) 3D coordinate points!
                for (ai.djl.ndarray.NDArray array : list) {
                    float[] floats = array.toFloatArray();
                    if (floats.length > 1000) { // The landmarks array will have ~1434 floats (478 points * X,Y,Z)
                        return floats;
                    }
                }
                throw new IllegalStateException("Face mesh tensor not found in ONNX output!");
            }

            @Override
            public ai.djl.translate.Batchifier getBatchifier() {
                return ai.djl.translate.Batchifier.STACK;
            }
        };

        // 2. Setup the criteria for how the model processes images
        Criteria<Image, float[]> criteria = Criteria.builder()
                .setTypes(Image.class, float[].class)
                .optModelPath(modelPath)
                .optTranslator(translator)
                .optEngine("OnnxRuntime") // Use Microsoft's blazing fast C++ engine
                .optDevice(Device.cpu()) // Force it to use CPU (since most web servers lack GPUs)
                .build();

        // 3. Load model into memory
        this.faceLandmarkModel = criteria.loadModel();

        // 4. Create the predictor (this is what we will call when a user uploads a selfie)
        this.faceLandmarkPredictor = faceLandmarkModel.newPredictor();

        System.out.println("ONNX Face Landmarker model successfully loaded into RAM!");
    }

    // This methog will be used in Phase 5 to actually scan the image

    public float[] analyzeFace(Image image) throws Exception {
        return faceLandmarkPredictor.predict(image);
    }

    // Clean up memory when Spring Boot shuts down

    @PreDestroy
    public void cleanup() {
        if (faceLandmarkPredictor != null) {
            faceLandmarkPredictor.close();
        }
        if (faceLandmarkModel != null) {
            faceLandmarkModel.close();
        }
    }

}
