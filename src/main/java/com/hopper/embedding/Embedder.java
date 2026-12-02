package com.hopper.embedding;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

import ai.djl.huggingface.tokenizers.Encoding;
import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

//turns text into a 384-number vector with all-MiniLM-L6-v2 (runs locally, no API)
public class Embedder implements AutoCloseable {
    public static final int DIMENSION = 384;
    private static final int MAX_TOKENS = 256; //longer text is cut off (the model was trained on up to 256)

    private final HuggingFaceTokenizer tokenizer;
    private final OrtEnvironment env;
    private final OrtSession session;

    //modelDir must contain model.onnx and tokenizer.json
    public Embedder(Path modelDir) throws IOException, OrtException {
        this.tokenizer = HuggingFaceTokenizer.builder()
            .optTokenizerPath(modelDir.resolve("tokenizer.json"))
            .optMaxLength(MAX_TOKENS)
            .optTruncation(true)
            .build();
        this.env = OrtEnvironment.getEnvironment();
        this.session = env.createSession(modelDir.resolve("model.onnx").toString(), new OrtSession.SessionOptions());
    }

    //text -> unit-length vector; similar meanings give nearby vectors
    public float[] embed(String text) throws OrtException {
        //1. tokenize: text -> token ids
        Encoding encoding = tokenizer.encode(text);
        long[] mask = encoding.getAttentionMask();

        //2. run the model: one 384-number vector per token
        try (OnnxTensor ids = OnnxTensor.createTensor(env, new long[][] {encoding.getIds()});
             OnnxTensor attention = OnnxTensor.createTensor(env, new long[][] {mask});
             OnnxTensor types = OnnxTensor.createTensor(env, new long[][] {encoding.getTypeIds()});
             OrtSession.Result result = session.run(
                 Map.of("input_ids", ids, "attention_mask", attention, "token_type_ids", types))) {

            float[][] tokenVectors = ((float[][][]) result.get(0).getValue())[0];
            //3 + 4. average the tokens into one vector, then scale it to length 1
            return normalize(meanPool(tokenVectors, mask));
        }
    }

    //average of the token vectors (only real tokens, mask == 1)
    private static float[] meanPool(float[][] tokenVectors, long[] mask) {
        float[] sum = new float[DIMENSION];
        int count = 0;
        for (int t = 0; t < tokenVectors.length; t++) {
            if (mask[t] == 0) {
                continue;
            }
            for (int i = 0; i < DIMENSION; i++) {
                sum[i] += tokenVectors[t][i];
            }
            count++;
        }
        for (int i = 0; i < DIMENSION; i++) {
            sum[i] /= count;
        }
        return sum;
    }

    //scales to length 1, so L2 distance ranks the same as cosine similarity
    private static float[] normalize(float[] vector) {
        double sumOfSquares = 0;
        for (float x : vector) {
            sumOfSquares += x * x;
        }
        float length = (float) Math.sqrt(sumOfSquares);
        for (int i = 0; i < vector.length; i++) {
            vector[i] /= length;
        }
        return vector;
    }

    @Override
    public void close() throws OrtException {
        session.close();
        tokenizer.close();
    }
}
