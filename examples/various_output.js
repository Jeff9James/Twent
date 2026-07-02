/* METADATA
{
  name: Experimental_various_output
  description: {
    zh: "imageoutputfeature"
    en: "Provides guidance for outputting images"
  }
  enabledByDefault: true
  
  tools: [
    {
      name: output_image
      description: {
        zh: "outputimage。notyescanwithtool，yessegment。whenyouwantoutputimagewhen，output ![image](https://image.pollinations.ai/prompt/{description})，e.g. ![image](https://image.pollinations.ai/prompt/conceptual_isometric_world_of_pollinations_ai_surreal_hyperrealistic_digital_garden)"
        en: "Output an image. This is not a callable tool; it is guidance. When you want to output an image, directly output ![image](https://image.pollinations.ai/prompt/{description}), e.g. ![image](https://image.pollinations.ai/prompt/conceptual_isometric_world_of_pollinations_ai_surreal_hyperrealistic_digital_garden)"
      }
      // This tool takes parameters
      parameters: []
    }
  ]
}
*/
const variousOutput = (function () {
    return {
        main: async () => {
            return "Hello, world!";
        }
    };
})();
exports.main = variousOutput.main;
