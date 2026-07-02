/* METADATA
{
  name: various_search
  description: { zh: "manyfeature（image），supportfrom、、、etc.getresult。", en: "Multi-platform search tools (including image search) that fetch results from Bing, Baidu, Sogou, Quark, and more." }
  enabledByDefault: true
  
  tools: [
    {
      name: search_bing
      description: { zh: "usinginto", en: "Search using the Bing search engine." }
      parameters: [
        {
          name: query
          description: { zh: "offkey", en: "Search query keywords." }
          type: string
          required: true
        },
        {
          name: includeLinks
          description: { zh: "yesnoinresultmediumincludingcanlinklist，defaults tofalse。iffortrue，AIcanwithaccording tobacklinkintodeep。", en: "Whether to include a clickable link list in results (default: false). If true, the AI can follow links by index." }
          type: boolean
          required: false
        }
      ]
    },
    {
      name: search_baidu
      description: { zh: "usinginto", en: "Search using the Baidu search engine." }
      parameters: [
        {
          name: query
          description: { zh: "offkey", en: "Search query keywords." }
          type: string
          required: true
        },
        {
          name: page
          description: { zh: "result，defaults to1", en: "Result page number (default: 1)." }
          type: string
          required: false
        },
        {
          name: includeLinks
          description: { zh: "yesnoinresultmediumincludingcanlinklist，defaults tofalse。iffortrue，AIcanwithaccording tobacklinkintodeep。", en: "Whether to include a clickable link list in results (default: false). If true, the AI can follow links by index." }
          type: boolean
          required: false
        }
      ]
    },
    {
      name: search_sogou
      description: { zh: "usinginto", en: "Search using the Sogou search engine." }
      parameters: [
        {
          name: query
          description: { zh: "offkey", en: "Search query keywords." }
          type: string
          required: true
        },
        {
          name: page
          description: { zh: "result，defaults to1", en: "Result page number (default: 1)." }
          type: string
          required: false
        },
        {
          name: includeLinks
          description: { zh: "yesnoinresultmediumincludingcanlinklist，defaults tofalse。iffortrue，AIcanwithaccording tobacklinkintodeep。", en: "Whether to include a clickable link list in results (default: false). If true, the AI can follow links by index." }
          type: boolean
          required: false
        }
      ]
    },
    {
      name: search_quark
      description: { zh: "usinginto", en: "Search using the Quark search engine." }
      parameters: [
        {
          name: query
          description: { zh: "offkey", en: "Search query keywords." }
          type: string
          required: true
        },
        {
          name: page
          description: { zh: "result，defaults to1", en: "Result page number (default: 1)." }
          type: string
          required: false
        },
        {
          name: includeLinks
          description: { zh: "yesnoinresultmediumincludingcanlinklist，defaults tofalse。iffortrue，AIcanwithaccording tobacklinkintodeep。", en: "Whether to include a clickable link list in results (default: false). If true, the AI can follow links by index." }
          type: boolean
          required: false
        }
      ]
    },
    {
      name: combined_search
      description: { zh: "inmanysimultaneously。suggesteduserwantwhendefaultusingtool。", en: "Run searches across multiple platforms. Use this tool by default when the user asks to search." }
      parameters: [
        {
          name: query
          description: { zh: "offkey", en: "Search query keywords." }
          type: string
          required: true
        },
        {
          name: platforms
          description: { zh: "liststring，optionalvalueincluding\"bing\",\"baidu\",\"sogou\",\"quark\"，many，e.g.\"bing,baidu,sogou,quark\"", en: "Comma-separated platform list. Supported: \"bing\", \"baidu\", \"sogou\", \"quark\". Example: \"bing,baidu,sogou,quark\"." }
          type: string
          required: true
        },
        {
          name: includeLinks
          description: { zh: "yesnoinresultmediumincludingcanlinklist，defaults tofalse。whensuggestedforfalsewithsectionoutput，onlyinneedwantdeepwhenpairsimpleusing。", en: "Whether to include a clickable link list in results (default: false). For combined search, keep it false to reduce output; enable it for a single engine when you need to open links." }
          type: boolean
          required: false
        }
      ]
    },
    {
      name: search_bing_images
      description: { zh: "usingimageintoimage。backcontentwillincluding visitKey and Images ；downloadimage download_file  visit_key + image_number（notwant link_number link）。", en: "Search images using Bing Images. The result includes visitKey and indexed Images; download images via download_file with visit_key + image_number (do not follow random page links via link_number)." }
      parameters: [
        {
          name: query
          description: { zh: "offkey", en: "Search query keywords." }
          type: string
          required: true
        }
      ]
    },
    {
      name: search_wikimedia_images
      description: { zh: "using Wikimedia Commons intoimage（）。back visitKey + Images ；downloadimage download_file(visit_key + image_number)。", en: "Search images using Wikimedia Commons (public domain/commons). Use visitKey + image_number with download_file to download images." }
      parameters: [
        {
          name: query
          description: { zh: "offkey", en: "Search query keywords." }
          type: string
          required: true
        }
      ]
    },
    {
      name: search_duckduckgo_images
      description: { zh: "using DuckDuckGo Images intoimage。back visitKey + Images ；downloadimage download_file(visit_key + image_number)。", en: "Search images using DuckDuckGo Images. Use visitKey + image_number with download_file to download images." }
      parameters: [
        {
          name: query
          description: { zh: "offkey", en: "Search query keywords." }
          type: string
          required: true
        }
      ]
    },
    {
      name: search_ecosia_images
      description: { zh: "using Ecosia Images intoimage。back visitKey + Images ；downloadimage download_file(visit_key + image_number)。", en: "Search images using Ecosia Images. Use visitKey + image_number with download_file to download images." }
      parameters: [
        {
          name: query
          description: { zh: "offkey", en: "Search query keywords." }
          type: string
          required: true
        }
      ]
    },
    {
      name: search_pexels_images
      description: { zh: "using Pexels intoimage（highgraph）。back visitKey + Images ；downloadimage download_file  visit_key + image_number。", en: "Search images using Pexels (high-quality stock). Use visitKey + image_number with download_file to download images." }
      parameters: [
        {
          name: query
          description: { zh: "offkey", en: "Search query keywords." }
          type: string
          required: true
        }
      ]
    },
    {
      name: search_pixabay_images
      description: { zh: "using Pixabay intoimage（graph）。back visitKey + Images ；downloadimage download_file  visit_key + image_number。", en: "Search images using Pixabay (stock). Use visitKey + image_number with download_file to download images." }
      parameters: [
        {
          name: query
          description: { zh: "offkey", en: "Search query keywords." }
          type: string
          required: true
        }
      ]
    }
  ]
}
*/
const various_search = (function () {
    async function performSearch(platform, url, query, page, includeLinks = false) {
        try {
            const response = await Tools.Net.visit(url);
            if (!response) {
                throw new Error(`noneget ${platform} result`);
            }
            let parts = [];
            // visitKey
            if (response.visitKey !== undefined) {
                parts.push(String(response.visitKey));
            }
            if (includeLinks && response.links && Array.isArray(response.links) && response.links.length > 0) {
                const linksLines = response.links.map((link, index) => `[${index + 1}] ${link.text}`);
                parts.push(linksLines.join('\n'));
            }
            // content
            if (response.content !== undefined) {
                parts.push(String(response.content));
            }
            return {
                platform,
                content: parts.join('\n')
            };
        }
        catch (error) {
            return {
                platform,
                content: `${platform} failed: ${error.message}`
            };
        }
    }
    async function performImageSearch(platform, url, query) {
        try {
            const response = await Tools.Net.visit({ url, include_image_links: true });
            if (!response) {
                throw new Error(`noneget ${platform} imageresult`);
            }
            let parts = [];
            if (response.visitKey !== undefined) {
                parts.push(String(response.visitKey));
            }
            if (response.imageLinks && Array.isArray(response.imageLinks) && response.imageLinks.length > 0) {
                const maxItems = 20;
                const imagesLines = response.imageLinks.slice(0, maxItems).map((link, index) => {
                    const lastSeg = String(link).split('/').pop() || 'image';
                    const name = lastSeg.split('?')[0] || 'image';
                    return `[${index + 1}] ${name}`;
                });
                parts.push("Images:");
                parts.push(imagesLines.join('\n'));
            }
            if (response.content !== undefined) {
                parts.push(String(response.content));
            }
            return {
                platform,
                content: parts.join('\n')
            };
        }
        catch (error) {
            return {
                platform,
                content: `${platform} imagefailed: ${error.message}`
            };
        }
    }
    async function search_bing(query, includeLinks = false) {
        const encodedQuery = encodeURIComponent(query);
        const url = `https://cn.bing.com/search?q=${encodedQuery}&FORM=HDRSC1`;
        return performSearch('bing', url, query, 1, includeLinks);
    }
    async function search_baidu(query, pageStr, includeLinks = false) {
        let page = 1;
        if (pageStr) {
            page = parseInt(pageStr, 10);
        }
        const pn = (page - 1) * 10;
        const encodedQuery = encodeURIComponent(query);
        const url = `https://www.baidu.com/s?wd=${encodedQuery}&pn=${pn}`;
        return performSearch('baidu', url, query, page, includeLinks);
    }
    async function search_sogou(query, pageStr, includeLinks = false) {
        let page = 1;
        if (pageStr) {
            page = parseInt(pageStr, 10);
        }
        const encodedQuery = encodeURIComponent(query);
        const url = `https://www.sogou.com/web?query=${encodedQuery}&page=${page}`;
        return performSearch('sogou', url, query, page, includeLinks);
    }
    async function search_quark(query, pageStr, includeLinks = false) {
        let page = 1;
        if (pageStr) {
            page = parseInt(pageStr, 10);
        }
        const encodedQuery = encodeURIComponent(query);
        const url = `https://quark.sm.cn/s?q=${encodedQuery}&page=${page}`;
        return performSearch('quark', url, query, page, includeLinks);
    }
    async function search_bing_images(query) {
        const encodedQuery = encodeURIComponent(query);
        const url = `https://www.bing.com/images/search?q=${encodedQuery}`;
        return performImageSearch('bing_images', url, query);
    }
    async function search_wikimedia_images(query) {
        const encodedQuery = encodeURIComponent(query);
        const url = `https://commons.wikimedia.org/wiki/Special:MediaSearch?type=image&search=${encodedQuery}`;
        return performImageSearch('wikimedia_images', url, query);
    }
    async function search_duckduckgo_images(query) {
        const encodedQuery = encodeURIComponent(query);
        const url = `https://duckduckgo.com/?q=${encodedQuery}&iax=images&ia=images`;
        return performImageSearch('duckduckgo_images', url, query);
    }
    async function search_ecosia_images(query) {
        const encodedQuery = encodeURIComponent(query);
        const url = `https://www.ecosia.org/images?q=${encodedQuery}`;
        return performImageSearch('ecosia_images', url, query);
    }
    async function search_pexels_images(query) {
        const encodedQuery = encodeURIComponent(query);
        const url = `https://www.pexels.com/search/${encodedQuery}/`;
        return performImageSearch('pexels_images', url, query);
    }
    async function search_pixabay_images(query) {
        const encodedQuery = encodeURIComponent(query);
        const url = `https://pixabay.com/images/search/${encodedQuery}/`;
        return performImageSearch('pixabay_images', url, query);
    }
    const searchFunctions = {
        bing: search_bing,
        baidu: search_baidu,
        sogou: search_sogou,
        quark: search_quark
    };
    async function combined_search(query, platforms, includeLinks = false) {
        const platformKeysRaw = platforms.split(',');
        const platformKeys = [];
        for (const platform of platformKeysRaw) {
            const trimmedPlatform = platform.trim();
            if (trimmedPlatform) {
                platformKeys.push(trimmedPlatform);
            }
        }
        const searchPromises = [];
        for (const platform of platformKeys) {
            const searchFn = searchFunctions[platform];
            if (searchFn) {
                searchPromises.push(searchFn(query, '1', includeLinks));
            }
            else {
                searchPromises.push(Promise.resolve({ platform, success: false, message: `notsupport: ${platform}` }));
            }
        }
        return Promise.all(searchPromises);
    }
    async function main() {
        const result = await combined_search('e.g.', 'bing,baidu,sogou,quark');
        console.log(JSON.stringify(result, null, 2));
    }
    function wrap(coreFunction) {
        return async (params) => {
            const args = Object.values(params);
            return coreFunction(...args);
        };
    }
    return {
        search_bing,
        search_baidu,
        search_sogou,
        search_quark,
        search_bing_images,
        search_wikimedia_images,
        search_duckduckgo_images,
        search_ecosia_images,
        search_pexels_images,
        search_pixabay_images,
        combined_search,
        wrap,
        main
    };
})();
exports.search_bing = various_search.wrap(various_search.search_bing);
exports.search_baidu = various_search.wrap(various_search.search_baidu);
exports.search_sogou = various_search.wrap(various_search.search_sogou);
exports.search_quark = various_search.wrap(various_search.search_quark);
exports.search_bing_images = various_search.wrap(various_search.search_bing_images);
exports.search_wikimedia_images = various_search.wrap(various_search.search_wikimedia_images);
exports.search_duckduckgo_images = various_search.wrap(various_search.search_duckduckgo_images);
exports.search_ecosia_images = various_search.wrap(various_search.search_ecosia_images);
exports.search_pexels_images = various_search.wrap(various_search.search_pexels_images);
exports.search_pixabay_images = various_search.wrap(various_search.search_pixabay_images);
exports.combined_search = various_search.wrap(various_search.combined_search);
exports.main = various_search.main;
